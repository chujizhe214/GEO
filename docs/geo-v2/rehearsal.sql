-- PostgreSQL 17 / psql. Run on a disposable copy of db/demo-dump-defense.sql.
-- Design rehearsal only. All changes are rolled back even on success.
\set ON_ERROR_STOP on
BEGIN;
CREATE SCHEMA geo_design;
SET LOCAL search_path=geo_design,pg_catalog;

CREATE TABLE workspace (
  id bigint PRIMARY KEY, display_name text NOT NULL
);
CREATE TABLE member (
  wid bigint REFERENCES workspace, account_id bigint REFERENCES public.workspace_account,
  role text NOT NULL CHECK(role IN ('ADMIN','OPERATOR','EDITOR','VIEWER')),
  PRIMARY KEY(wid,account_id)
);
CREATE TABLE subject (
  wid bigint REFERENCES workspace, id bigint, name text NOT NULL,
  aliases text, site text, kind text NOT NULL CHECK(kind IN ('SELF','PEER')),
  PRIMARY KEY(wid,id)
);
CREATE UNIQUE INDEX one_self ON subject(wid) WHERE kind='SELF';
CREATE UNIQUE INDEX scoped_name ON subject(wid,lower(trim(name)));
CREATE TABLE question (
  wid bigint REFERENCES workspace, id bigint, prompt text NOT NULL, PRIMARY KEY(wid,id)
);
CREATE TABLE observation (
  wid bigint, id bigint, qid bigint NOT NULL, engine text NOT NULL, model text,
  surface text NOT NULL CHECK(surface IN ('API','WEB','APP')), captured timestamptz NOT NULL,
  PRIMARY KEY(wid,id), UNIQUE(wid,qid,id), FOREIGN KEY(wid,qid) REFERENCES question
);
CREATE INDEX scope_time ON observation(wid, captured, engine, surface);
CREATE TABLE mention (
  wid bigint, oid bigint, sid bigint, hit boolean NOT NULL,
  place int CHECK(place>0), evidence text,
  CHECK(hit OR place IS NULL), PRIMARY KEY(wid,oid,sid),
  FOREIGN KEY(wid,oid) REFERENCES observation, FOREIGN KEY(wid,sid) REFERENCES subject
);
CREATE TABLE citation (
  wid bigint, id bigint, oid bigint NOT NULL, url text NOT NULL,
  kind text NOT NULL CHECK(kind IN ('SOURCE','TEXT_URL','UNKNOWN')),
  PRIMARY KEY(wid,id), FOREIGN KEY(wid,oid) REFERENCES observation
);
CREATE TABLE task (
  wid bigint, id bigint, qid bigint NOT NULL, filters jsonb NOT NULL,
  PRIMARY KEY(wid,id), UNIQUE(wid,qid,id), FOREIGN KEY(wid,qid) REFERENCES question
);
CREATE TABLE task_evidence (
  wid bigint, tid bigint, qid bigint NOT NULL, oid bigint, PRIMARY KEY(wid,tid,oid),
  FOREIGN KEY(wid,qid,tid) REFERENCES task(wid,qid,id),
  FOREIGN KEY(wid,qid,oid) REFERENCES observation(wid,qid,id)
);
CREATE TABLE manuscript (
  wid bigint REFERENCES workspace, id bigint, tid bigint,
  PRIMARY KEY(wid,id), FOREIGN KEY(wid,tid) REFERENCES task
);
CREATE TABLE publication (
  wid bigint, id bigint, article_id bigint NOT NULL, url text, published_at timestamptz, cost int CHECK(cost>=0),
  PRIMARY KEY(wid,id), FOREIGN KEY(wid,article_id) REFERENCES manuscript
);
CREATE TABLE attribution (
  wid bigint, publication_id bigint, citation_id bigint, verified boolean NOT NULL DEFAULT false,
  PRIMARY KEY(wid,publication_id,citation_id),
  FOREIGN KEY(wid,publication_id) REFERENCES publication, FOREIGN KEY(wid,citation_id) REFERENCES citation
);

-- Only a brand with an existing grant becomes a workspace. No implicit rivals.
INSERT INTO workspace SELECT DISTINCT b.id,b.name FROM public.brand b
JOIN public.workspace_account_brand_ids g ON b.id=g.brand_ids;
INSERT INTO member SELECT g.brand_ids,a.id,a.role FROM public.workspace_account a
JOIN public.workspace_account_brand_ids g ON g.workspace_account_id=a.id;
INSERT INTO subject SELECT w.id,b.id,b.name,b.aliases,NULL,'SELF' FROM workspace w JOIN public.brand b USING(id);
INSERT INTO question SELECT brand_id,id,text FROM public.monitor_question;
-- The defense backup contains API calls only. Never infer surface this way on other datasets.
INSERT INTO observation SELECT brand_id,id,question_id,engine,model,'API',collected_at
FROM public.prompt_response WHERE demo_seed IS FALSE AND error_message IS NULL AND nullif(trim(raw_answer),'') IS NOT NULL;
INSERT INTO mention SELECT o.wid,o.id,o.wid,r.brand_mentioned,NULLIF(r.mention_rank,0),r.evidence
FROM observation o JOIN public.prompt_response r ON r.id=o.id AND r.brand_id=o.wid;
INSERT INTO citation SELECT brand_id,id,response_id,url,'UNKNOWN' FROM public.citation;
INSERT INTO manuscript SELECT brand_id,id,NULL FROM public.article;
INSERT INTO publication SELECT brand_id,id,article_id,publication_url,NULL,cost FROM public.publish_order;

CREATE FUNCTION metrics(scope_id bigint, since_at timestamptz DEFAULT '-infinity',
  until_at timestamptz DEFAULT 'infinity', engine_name text DEFAULT NULL, terminal text DEFAULT NULL)
RETURNS TABLE(questions bigint, answers bigint, question_hit numeric, first_pick numeric, top_three numeric, answer_hit numeric)
LANGUAGE SQL STABLE AS $$
 WITH per_question AS (
   SELECT o.qid,count(*) AS n,count(*) FILTER(WHERE m.hit) AS hits,
     bool_or(m.place=1) AS first_hit,bool_or(m.place<=3) AS top_hit
   FROM geo_design.observation o JOIN geo_design.mention m ON m.wid=o.wid AND m.oid=o.id
   JOIN geo_design.subject s ON s.wid=m.wid AND s.id=m.sid AND s.kind='SELF'
   WHERE o.wid=scope_id AND o.captured>=since_at AND o.captured<until_at
     AND (engine_name IS NULL OR o.engine=engine_name) AND (terminal IS NULL OR o.surface=terminal)
   GROUP BY o.qid
 )
 SELECT count(*),coalesce(sum(n),0)::bigint,
   round(100.0*count(*) FILTER(WHERE hits>0)/nullif(count(*),0),1),
   round(100.0*count(*) FILTER(WHERE first_hit)/nullif(count(*),0),1),
   round(100.0*count(*) FILTER(WHERE top_hit)/nullif(count(*),0),1),
   round(100.0*sum(hits)/nullif(sum(n),0),1) FROM per_question
$$;
SELECT w.display_name,m.* FROM workspace w CROSS JOIN LATERAL metrics(w.id) m ORDER BY w.id;
DO $$
BEGIN
 IF (SELECT count(*) FROM member)<>3 OR (SELECT count(*) FROM observation)<>32
 OR NOT EXISTS(SELECT 1 FROM metrics(1) WHERE questions=6 AND answers=19 AND question_hit=83.3 AND first_pick=50 AND top_three=66.7 AND answer_hit=94.7)
 OR NOT EXISTS(SELECT 1 FROM metrics(2) WHERE questions=4 AND answers=13 AND question_hit=75 AND answer_hit=92.3)
 OR NOT EXISTS(SELECT 1 FROM metrics(1,terminal=>'APP') WHERE answers=0 AND question_hit IS NULL)
 THEN RAISE EXCEPTION 'Unexpected snapshot or metric mismatch'; END IF;
 INSERT INTO task VALUES (1,1,8,'{}');
 INSERT INTO task_evidence VALUES (1,1,8,31);
 BEGIN
   INSERT INTO task_evidence VALUES (1,1,8,26);
   RAISE EXCEPTION 'Cross-workspace evidence unexpectedly accepted';
 EXCEPTION WHEN foreign_key_violation THEN NULL;
 END;
 BEGIN
   INSERT INTO task_evidence VALUES (1,1,8,30);
   RAISE EXCEPTION 'Evidence for a different question unexpectedly accepted';
 EXCEPTION WHEN foreign_key_violation THEN NULL;
 END;
END $$;
ROLLBACK;
