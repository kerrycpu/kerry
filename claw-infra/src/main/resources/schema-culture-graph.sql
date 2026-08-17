CREATE TABLE IF NOT EXISTS culture_nodes (
    id VARCHAR(64) PRIMARY KEY,
    parent_id VARCHAR(64) REFERENCES culture_nodes(id),
    kind VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    wikidata_id VARCHAR(32),
    exist_from INTEGER,
    exist_to INTEGER,
    lng DOUBLE PRECISION,
    lat DOUBLE PRECISION,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_culture_nodes_parent ON culture_nodes(parent_id);

CREATE TABLE IF NOT EXISTS culture_edges (
    id BIGSERIAL PRIMARY KEY,
    from_id VARCHAR(64) NOT NULL REFERENCES culture_nodes(id),
    to_id VARCHAR(64) NOT NULL REFERENCES culture_nodes(id),
    medium VARCHAR(128) NOT NULL,
    time_from INTEGER,
    time_to INTEGER,
    time_label VARCHAR(64) NOT NULL,
    confidence VARCHAR(16) NOT NULL,
    source_title VARCHAR(256) NOT NULL,
    source_url TEXT,
    source_cite TEXT,
    note TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CHECK (from_id <> to_id),
    CHECK (confidence IN ('certain', 'likely', 'disputed'))
);
CREATE INDEX IF NOT EXISTS idx_culture_edges_from ON culture_edges(from_id);
CREATE INDEX IF NOT EXISTS idx_culture_edges_to ON culture_edges(to_id);

INSERT INTO culture_nodes (id, parent_id, kind, name, display_name, lng, lat) VALUES
('zhonghua', NULL, 'sphere', '中华文明', '中国', 105, 35),
('japan', NULL, 'sphere', '日本文化', '日本', 138, 36),
('india', NULL, 'sphere', '印度文明', '印度', 78, 22),
('huaxia', 'zhonghua', 'region', '华夏', '华夏', 113, 34),
('tibet', 'zhonghua', 'region', '藏', '藏', 90, 30),
('mongolia', 'zhonghua', 'region', '蒙古', '蒙古', 103, 44),
('western-regions', 'zhonghua', 'region', '西域', '西域', 84, 41)
ON CONFLICT (id) DO NOTHING;

INSERT INTO culture_edges (from_id, to_id, medium, time_from, time_to, time_label, confidence, source_title, source_url, note)
SELECT 'huaxia', 'japan', '汉字', 400, 900, '5–9 世纪', 'certain',
       '中国大百科全书·汉字', 'https://www.zgbk.com/', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM culture_edges WHERE from_id='huaxia' AND to_id='japan' AND medium='汉字'
);

INSERT INTO culture_edges (from_id, to_id, medium, time_from, time_to, time_label, confidence, source_title, source_url, note)
SELECT 'india', 'western-regions', '佛教', 1, 400, '约 1–4 世纪', 'certain',
       '中国大百科全书·佛教', 'https://www.zgbk.com/', NULL
WHERE NOT EXISTS (
    SELECT 1 FROM culture_edges WHERE from_id='india' AND to_id='western-regions' AND medium='佛教'
);

INSERT INTO culture_edges (from_id, to_id, medium, time_from, time_to, time_label, confidence, source_title, source_url, note)
SELECT 'india', 'tibet', '佛教', 600, 800, '7–8 世纪', 'likely',
       '中国大百科全书·藏传佛教', 'https://www.zgbk.com/', '传入路径与时间有不同说法'
WHERE NOT EXISTS (
    SELECT 1 FROM culture_edges WHERE from_id='india' AND to_id='tibet' AND medium='佛教'
);
