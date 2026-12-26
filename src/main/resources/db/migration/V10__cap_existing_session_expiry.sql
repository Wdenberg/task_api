UPDATE tb_refresh_tokens
SET expiry_date = created_at + INTERVAL '168 hours'
WHERE expiry_date > created_at + INTERVAL '168 hours';
