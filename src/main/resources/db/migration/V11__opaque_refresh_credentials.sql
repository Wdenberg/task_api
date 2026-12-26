-- A versão anterior emitia JWTs para ambos os usos. Conserve o histórico de dispositivos.
UPDATE tb_refresh_tokens SET revoked = TRUE WHERE NOT revoked;
ALTER TABLE tb_refresh_tokens DROP COLUMN jti;
ALTER TABLE tb_refresh_tokens RENAME COLUMN token TO current_digest;

CREATE TABLE tb_refresh_credentials (
    digest VARCHAR(64) PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES tb_refresh_tokens(id) ON DELETE CASCADE
);
CREATE INDEX idx_refresh_credentials_session ON tb_refresh_credentials(session_id);
