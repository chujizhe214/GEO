package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Service
public record LocalIndex(CitationRepository citations, PublicationRepository pages, ObjectMapper json) {
    // An optional search key is frozen with the draft. Only the actual source context goes to the model.
    public record Passage(String key, String title, String url, String kind, String text,
                          @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                          String indexText) {
        public Passage(String key,String title,String url,String kind,String text) {
            this(key,title,url,kind,text,null);
        }
        String embedding(){return indexText==null ? title+"\n"+text : indexText;}
        Passage document(){return indexText==null ? this : new Passage(key,title,url,kind,text);}
    }
    public record Hit(Passage passage, double score) {}

    public List<Passage> corpus(Long brand) {
        var data = new ArrayList<Passage>();
        var urls = new HashSet<String>();
        for (var c : citations.findByBrandIdOrderByCollectedAtDescIdDesc(brand)) {
            if (data.size() >= 100) break;
            if (!Set.of("CITED","SEARCH_RESULT").contains(Objects.toString(c.origin,""))
                    || c.snippet == null || c.snippet.isBlank() || !urls.add(c.url)) continue;
            data.add(source(c));
        }
        for (var p : pages.findByBrandIdOrderByIdDesc(brand)) {
            // Source notes may repeat the verbatim monitoring prompt. Only index the article itself.
            String body = p.body.split("\n\n资料说明\n",2)[0];
            data.addAll(split("P"+p.id,p.title,p.path(),body));
        }
        return data;
    }

    static Passage source(com.geodemo.domain.Citation c) {
        return new Passage("S" + c.id, Objects.toString(c.title,""), c.url, c.origin,
                c.snippet.substring(0, Math.min(350,c.snippet.length())));
    }

    static List<Passage> split(String key,String title,String path,String body) {
        var rows=new ArrayList<Passage>();
        for (int i=0;i<body.length();i+=300) {
            rows.add(new Passage(key,title,path,"LOCAL",body.substring(i,Math.min(i+380,body.length()))));
            if (i+380>=body.length()) break;
        }
        return rows;
    }

    double[][] vectors(String question, List<Passage> corpus) {
        var texts = new ArrayList<String>();
        texts.add("为这个句子生成表示以用于检索相关文章：" + question);
        for (var p : corpus) texts.add(p.embedding());
        return encode(texts);
    }

    public List<Hit> search(String question, List<Passage> corpus) {
        if (corpus.isEmpty()) return List.of();
        var vectors = vectors(question, corpus);
        var best = new LinkedHashMap<String, Hit>();
        for (int i=0; i<corpus.size(); i++) {
            var p = corpus.get(i);
            var hit = new Hit(p, cosine(vectors[0], vectors[i+1]));
            best.merge(p.key, hit, (a,b) -> a.score >= b.score ? a : b);
        }
        return best.values().stream().sorted(Comparator.comparingDouble(Hit::score).reversed()
                .thenComparing(h->h.passage.key)).toList();
    }

    static double cosine(double[] a, double[] b) {
        double dot=0;
        for (int i=0; i<a.length; i++) dot+=a[i]*b[i];
        return dot;
    }

    synchronized double[][] encode(List<String> texts) {
        var root = Path.of(System.getProperty("user.home"),"QMZY-GEO","real");
        var py = root.resolve("encoder/Scripts/python.exe");
        Path script=null, output=null;
        Process worker=null;
        try {
            script = Files.createTempFile("geo-bge-", ".py");
            output = Files.createTempFile("geo-bge-", ".json");
            try (var stream = getClass().getResourceAsStream("/encode.py")) {
                Files.copy(Objects.requireNonNull(stream), script, StandardCopyOption.REPLACE_EXISTING);
            }
            worker = new ProcessBuilder(py.toString(), "-X", "utf8", script.toString(), root.resolve("bge").toString())
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try (var stdin = worker.getOutputStream()) { json.writeValue(stdin,texts); }
            if (!worker.waitFor(90, TimeUnit.SECONDS) || worker.exitValue()!=0)
                throw new IllegalStateException("向量计算超时或失败");
            var rows = json.readValue(output.toFile(), double[][].class);
            if (rows.length!=texts.size() || Arrays.stream(rows).anyMatch(r -> r.length!=512))
                throw new IllegalStateException("向量数量或维度异常");
            return rows;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"本机向量模型不可用，请检查 setup-embeddings.ps1 和服务日志");
        } finally {
            if (worker!=null && worker.isAlive()) worker.destroyForcibly();
            if (output!=null) output.toFile().delete();
            if (script!=null) script.toFile().delete();
        }
    }
}
