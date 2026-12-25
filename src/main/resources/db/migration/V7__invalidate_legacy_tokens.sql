-- JWTs antigos não têm tipo nem identificador de sessão. Preserve o histórico.
UPDATE tb_refresh_tokens
SET revoked = TRUE, token = encode(sha256(convert_to(token, 'UTF8')), 'hex')
WHERE length(token) <> 64;
