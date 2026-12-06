UPDATE BOOK_METADATA_TAG
SET tag = lower(trim(tag));

delete from BOOK_METADATA_TAG a using BOOK_METADATA_TAG b where a.tag=b.tag and a.BOOK_ID=b.BOOK_ID and a.ctid > b.ctid;


UPDATE SERIES_METADATA_TAG
SET tag = lower(trim(tag));

delete from SERIES_METADATA_TAG a using SERIES_METADATA_TAG b where a.tag=b.tag and a.SERIES_ID=b.SERIES_ID and a.ctid > b.ctid;


UPDATE SERIES_METADATA_GENRE
SET GENRE = lower(trim(GENRE));

delete from SERIES_METADATA_GENRE a using SERIES_METADATA_GENRE b where a.GENRE=b.GENRE and a.SERIES_ID=b.SERIES_ID and a.ctid > b.ctid;