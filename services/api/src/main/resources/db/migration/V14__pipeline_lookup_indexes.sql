-- ==============================================================================
-- EARTHPULSE Database Schema Migration V14
-- Additive indexes for two hot, currently unindexed lookups.
--
-- 1. processed_articles.canonical_url
--    DuplicateSyndicationStage calls findByCanonicalUrl() once per processed
--    article (services/api/.../stage/DuplicateSyndicationStage.java). Without an
--    index this is a sequential scan of processed_articles for every article,
--    and its cost grows linearly with the table.
--
-- 2. collected_articles (publisher_id, content_fingerprint)
--    The Scrapy crawler's dedup pipeline calls
--    `SELECT 1 FROM collected_articles WHERE publisher_id = %s AND
--     content_fingerprint = %s` once per crawled item
--    (services/crawler/crawler/database/article_repository.py) with no
--    supporting index. The partial predicate keeps the index small because
--    fingerprint is only populated for crawled articles.
--
-- Safety: CREATE INDEX IF NOT EXISTS only; no columns, constraints, or rows are
-- changed. Both indexes are additive and can be dropped without data loss.
-- ==============================================================================

CREATE INDEX IF NOT EXISTS idx_processed_articles_canonical_url
    ON processed_articles (canonical_url);

CREATE INDEX IF NOT EXISTS idx_collected_articles_publisher_fingerprint
    ON collected_articles (publisher_id, content_fingerprint)
    WHERE content_fingerprint IS NOT NULL;
