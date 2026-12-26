-- Repara bancos em que a V9 consta como aplicada, mas a tabela não existe.
-- Em bancos íntegros não altera nada.
CREATE TABLE IF NOT EXISTS tb_profile_photos (
    user_id UUID PRIMARY KEY REFERENCES tb_users(id) ON DELETE CASCADE,
    media_type VARCHAR(10) NOT NULL CHECK (media_type IN ('image/jpeg', 'image/png')),
    content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 5242880)
);
