"""Private BGE worker. stdin is a JSON array, stdout contains normalized vectors only."""
import sys, sqlite3, json, hashlib, pathlib
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

root = pathlib.Path(sys.argv[1])
config = ort.SessionOptions()
config.intra_op_num_threads = 3
model = ort.InferenceSession(str(root / 'model_quantized.onnx'), config, providers=['CPUExecutionProvider'])
tokenizer = Tokenizer.from_file(str(root / 'tokenizer.json'))
tokenizer.enable_truncation(max_length=512)
tokenizer.enable_padding()
texts = json.load(sys.stdin)
keys = [hashlib.sha256(t.encode()).hexdigest() for t in texts]
db = sqlite3.connect(root / 'vectors-v1.db', timeout=15)
db.execute('create table if not exists vectors (key text primary key, data blob)')
vectors = {}
for key in keys:
    hit = db.execute('select data from vectors where key=?', (key,)).fetchone()
    if hit:
        vectors[key] = np.frombuffer(hit[0], dtype=np.float32)
missing = [i for i, key in enumerate(keys) if key not in vectors]
for start in range(0, len(missing), 8):
    batch = missing[start:start + 8]
    for_batch = tokenizer.encode_batch([texts[i] for i in batch])
    inputs = {k: np.array([getattr(x, v) for x in for_batch], dtype=np.int64)
              for k, v in [('input_ids','ids'), ('attention_mask','attention_mask'), ('token_type_ids','type_ids')]}
    cls = model.run(None, inputs)[0][:, 0]
    for i, vector in zip(batch, cls):
        vectors[keys[i]] = vector / np.linalg.norm(vector)
    with db:
        db.executemany('insert or ignore into vectors values (?, ?)',
                       [(keys[i], vectors[keys[i]].tobytes()) for i in batch])
json.dump([vectors[key].tolist() for key in keys], sys.stdout, allow_nan=False)
