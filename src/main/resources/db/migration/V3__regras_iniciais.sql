-- Regras iniciais (versão 1). Depois disso, toda mudança passa pela API de regras,
-- que grava uma nova versão aqui e publica no tópico compactado `rules`.
-- O porquê de cada regra e de cada número está em docs/regras.md.

INSERT INTO rule_version (rule_id, version, name, mode, weight, condition, created_by) VALUES
('valor-alto', 1, 'Valor acima de R$ 10.000', 'ACTIVE', 0.400,
 '{"type":"AMOUNT_ABOVE","amount":"10000.00","currency":"BRL"}', 'migracao'),

('velocidade-2min', 1, '5 ou mais transações do cliente em 2 minutos', 'ACTIVE', 0.500,
 '{"type":"VELOCITY","minCount":5,"window":"PT2M"}', 'migracao'),

('desvio-perfil', 1, 'Valor acima de 5x a média do cliente', 'ACTIVE', 0.300,
 '{"type":"PROFILE_DEVIATION","multiplier":"5","minHistory":5}', 'migracao'),

('lista-bloqueio', 1, 'Comerciante ou dispositivo em lista de bloqueio', 'ACTIVE', 0.900,
 '{"type":"ANY_OF","rules":[
    {"type":"BLOCKLIST","field":"MERCHANT","values":["merchant-bloqueado-1","merchant-bloqueado-2"]},
    {"type":"BLOCKLIST","field":"DEVICE","values":["device-bloqueado-1"]}
 ]}', 'migracao'),

('ecommerce-dispositivo-novo', 1, 'E-commerce acima de R$ 3.000 em dispositivo nunca visto', 'ACTIVE', 0.300,
 '{"type":"ALL_OF","rules":[
    {"type":"AMOUNT_ABOVE","amount":"3000.00","currency":"BRL"},
    {"type":"CHANNEL_IN","channels":["ECOMMERCE"]},
    {"type":"NOT","rule":{"type":"KNOWN_DEVICE"}}
 ]}', 'migracao');
