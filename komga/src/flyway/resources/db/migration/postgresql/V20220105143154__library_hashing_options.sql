alter table library
    add column HASH_FILES boolean NOT NULL DEFAULT true;
alter table library
    add column HASH_PAGES boolean NOT NULL DEFAULT false;
alter table library
    add column ANALYZE_DIMENSIONS boolean NOT NULL DEFAULT true;