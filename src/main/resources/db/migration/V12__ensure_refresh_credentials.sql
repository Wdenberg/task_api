-- Repara bancos em que a V11 consta como aplicada, mas a tabela não existe.
-- Em bancos íntegros não altera nada.
CREATE TABLE IF NOT EXISTS tb_refresh_credentials (
    digest VARCHAR(64) PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES tb_refresh_tokens(id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_refresh_credentials_session ON tb_refresh_credentials(session_id);
