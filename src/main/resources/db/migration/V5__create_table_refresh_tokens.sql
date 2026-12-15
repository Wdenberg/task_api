-- V5: Tabela de refresh tokens para controle de sessão e revogação

CREATE TABLE tb_refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    token VARCHAR(500) NOT NULL UNIQUE,
    jti VARCHAR(255) NOT NULL UNIQUE,
    user_id UUID NOT NULL,
    expiry_date TIMESTAMP NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_refresh_token_user
        FOREIGN KEY (user_id)
        REFERENCES tb_users(id)
        ON DELETE CASCADE
);

CREATE INDEX idx_refresh_tokens_user_id ON tb_refresh_tokens(user_id);
CREATE INDEX idx_refresh_tokens_jti ON tb_refresh_tokens(jti);
CREATE INDEX idx_refresh_tokens_expiry ON tb_refresh_tokens(expiry_date);
