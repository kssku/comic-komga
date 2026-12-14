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
    CREATED_AT datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    STARTED_AT datetime     NULL,
    FINISHED_AT datetime    NULL
);

CREATE INDEX idx__download_job__state ON DOWNLOAD_JOB (STATE, CREATED_AT);
