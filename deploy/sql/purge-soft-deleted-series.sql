BEGIN;

CREATE TEMP TABLE del_series ON COMMIT DROP AS
  SELECT id FROM series WHERE deleted_date IS NOT NULL;

CREATE TEMP TABLE del_books ON COMMIT DROP AS
  SELECT id FROM book WHERE series_id IN (SELECT id FROM del_series);

DELETE FROM media_page WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM media_file WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata_author WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata_tag WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata_link WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata_notable_entities WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata_aggregation_tag WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM book_metadata_aggregation WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM thumbnail_book WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM read_progress WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM readlist_book WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_projection WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book_metadata WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM media WHERE book_id IN (SELECT id FROM del_books);
DELETE FROM book WHERE series_id IN (SELECT id FROM del_series);

DELETE FROM collection_series WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM read_progress_series WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM series_metadata_genre WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM series_metadata_sharing WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM series_metadata_link WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM thumbnail_series WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM series_metadata WHERE series_id IN (SELECT id FROM del_series);
DELETE FROM series WHERE id IN (SELECT id FROM del_series);

COMMIT;

SELECT 'series_left' AS t, count(*) FROM series WHERE url LIKE '%/jm/series/1000001-1050000/1000354/'
UNION ALL SELECT 'series_deleted_left', count(*) FROM series WHERE deleted_date IS NOT NULL;
