param(
    [string] $Python = "python",
    [string] $ModelHost = "https://hf-mirror.com",
    [string] $PackageIndex = "https://pypi.tuna.tsinghua.edu.cn/simple"
)
$ErrorActionPreference = "Stop"
$base = Join-Path $env:USERPROFILE 'QMZY-GEO\real'
$models = Join-Path $base 'bge'
$venv = Join-Path $base 'encoder'
$exe = Join-Path $venv 'Scripts\python.exe'
New-Item -ItemType Directory -Force -Path $models | Out-Null
if (!(Test-Path -LiteralPath $exe)) {
    & $Python -m venv $venv
    if ($LASTEXITCODE) { throw 'Creating Python environment failed. Use 64-bit Python 3.12.' }
}
& $exe -c 'import numpy, tokenizers, onnxruntime as ort; assert tuple(map(int,ort.__version__.split(chr(46)))) == (1,20,1)'
if ($LASTEXITCODE) {
    & $exe -m pip install -i $PackageIndex numpy==2.2.6 tokenizers==0.21.4 onnxruntime==1.20.1 msvc-runtime
    if ($LASTEXITCODE) { throw 'Python packages unavailable' }
}
$revision = '75c43b069aac4d136ba6bc1122f995fedcfd2781'
function Install-VerifiedModelFile([string] $Remote, [string] $Hash) {
    $file = Join-Path $models (Split-Path -Leaf $Remote)
    if ((Test-Path -LiteralPath $file) -and ((Get-FileHash -LiteralPath $file).Hash -eq $Hash)) { return }
    $tmp = "$file.part"
    $url = "$ModelHost/Xenova/bge-small-zh-v1.5/resolve/$revision/$Remote"
    & curl.exe -fsSL --retry 2 --max-time 200 -o $tmp $url
    if ($LASTEXITCODE -or (Get-FileHash -LiteralPath $tmp).Hash -ne $Hash) { throw "Download or hash check failed for $Remote" }
    Move-Item -LiteralPath $tmp -Destination $file -Force
}
Install-VerifiedModelFile 'tokenizer.json' '48CEA5D44424912A6FD1EA647BF4FE50B55AB8B1E5879C3275F80E339E8FAE26'
Install-VerifiedModelFile 'onnx/model_quantized.onnx' '15B717C382BCB518BA457B93EA6850EDE7F4F1CD8937454AA06972366CD19BCC'
$scriptPath = Join-Path $PSScriptRoot 'server\src\main\resources\encode.py'
'["test"]' | & $exe -X utf8 $scriptPath $models | Out-Null
if ($LASTEXITCODE) { throw 'BGE local encoding failed' }
Write-Host 'BGE encoder is ready.'
