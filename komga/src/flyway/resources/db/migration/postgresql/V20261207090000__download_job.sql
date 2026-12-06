CREATE TABLE DOWNLOAD_JOB
(
    ID         varchar(32)  NOT NULL PRIMARY KEY,
    KIND       varchar(16)  NOT NULL,
    SOURCE_ID  varchar(32)  NOT NULL,
    TARGET_ID  varchar(64)  NOT NULL,
    CHAPTER_ID varchar(64)  NULL,
    STATE      varchar(16)  NOT NULL,
    MESSAGE    text         NULL,
    PAGES      int          NOT NULL DEFAULT 0,
    BYTES      bigint       NOT NULL DEFAULT 0,
    PATH       text         NULL,
    CREATED_AT timestamp    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    STARTED_AT timestamp    NULL,
    FINISHED_AT timestamp   NULL
);

CREATE INDEX idx__download_job__state ON DOWNLOAD_JOB (STATE, CREATED_AT);
