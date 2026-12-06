CREATE TABLE USER_ROLE
(
    USER_ID varchar NOT NULL,
    ROLE    varchar NOT NULL,
    PRIMARY KEY (USER_ID, ROLE),
    FOREIGN KEY (USER_ID) REFERENCES "USER" (ID)
);

insert into USER_ROLE select id, 'ADMIN' from "USER" where role_admin = true;
insert into USER_ROLE select id, 'KOREADER_SYNC' from "USER" where role_admin = true;
insert into USER_ROLE select id, 'FILE_DOWNLOAD' from "USER" where role_file_download = true;
insert into USER_ROLE select id, 'PAGE_STREAMING' from "USER" where role_page_streaming = true;
insert into USER_ROLE select id, 'KOBO_SYNC' from "USER" where role_kobo_sync = true;

ALTER TABLE "USER"
    DROP COLUMN ROLE_ADMIN,
    DROP COLUMN ROLE_FILE_DOWNLOAD,
    DROP COLUMN ROLE_PAGE_STREAMING,
    DROP COLUMN ROLE_KOBO_SYNC;
