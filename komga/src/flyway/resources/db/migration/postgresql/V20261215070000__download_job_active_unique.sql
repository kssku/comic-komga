-- 2026-12-15：submit() 的 check-then-insert 有并发竞态，并发提交会产生重复的 Queued/Running 任务。
-- 先取消历史重复（保留每组最早的一条），再加部分唯一索引从根上杜绝。
UPDATE download_job d
SET state = 'Cancelled',
    message = COALESCE(message, '重复的进行中任务（迁移去重）'),
    finished_at = COALESCE(finished_at, CURRENT_TIMESTAMP)
WHERE d.state IN ('Queued', 'Running')
  AND EXISTS (
    SELECT 1
    FROM download_job e
    WHERE e.kind = d.kind
      AND e.source_id = d.source_id
      AND e.target_id = d.target_id
      AND COALESCE(e.chapter_id, '') = COALESCE(d.chapter_id, '')
      AND e.state IN ('Queued', 'Running')
      AND (e.created_at < d.created_at OR (e.created_at = d.created_at AND e.id < d.id))
  );

CREATE UNIQUE INDEX IF NOT EXISTS idx__download_job__active_unique
  ON download_job (kind, source_id, target_id, COALESCE(chapter_id, ''))
  WHERE state IN ('Queued', 'Running');
