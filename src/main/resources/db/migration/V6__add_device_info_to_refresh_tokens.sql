-- V6: Adiciona informações de dispositivo aos refresh tokens

ALTER TABLE tb_refresh_tokens
    ADD COLUMN user_agent VARCHAR(500),
    ADD COLUMN ip_address VARCHAR(45),
    ADD COLUMN device_name VARCHAR(200);

CREATE INDEX idx_refresh_tokens_created_at ON tb_refresh_tokens(created_at);
