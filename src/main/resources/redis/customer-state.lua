-- Registra a transação no estado do cliente e devolve o estado, numa ida e volta só.
--
-- Janela deslizante de velocidade: sliding window log num sorted set.
--   ZADD com o timestamp do evento como score; ZREMRANGEBYSCORE remove o que saiu da maior
--   janela; ZRANGEBYSCORE devolve os timestamps que restaram. O(log n) por operação, exato.
--   O membro é o transactionId, então reprocessar o mesmo evento não conta duas vezes.
-- Perfil: contagem e soma dos valores (para a média), e o conjunto de dispositivos vistos.
--   Só é atualizado se a transação é nova no sorted set (ZADD devolveu 1), pelo mesmo motivo.
--
-- KEYS[1] = janela (zset), KEYS[2] = perfil (hash), KEYS[3] = dispositivos (set)
-- ARGV[1] = transactionId, ARGV[2] = timestamp do evento (ms), ARGV[3] = maior janela (ms),
-- ARGV[4] = valor (decimal em string), ARGV[5] = deviceId ('' se não houver),
-- ARGV[6] = TTL do perfil e dispositivos (s)
-- Retorna {timestamps na janela (lista), contagem anterior, soma anterior, dispositivo conhecido (1/0)}

local windowKey, profileKey, devicesKey = KEYS[1], KEYS[2], KEYS[3]
local txId = ARGV[1]
local ts = tonumber(ARGV[2])
local maxWindow = tonumber(ARGV[3])
local amount = ARGV[4]
local device = ARGV[5]
local profileTtl = tonumber(ARGV[6])

-- Estado ANTERIOR à transação atual (a média não pode incluir o próprio valor).
local profile = redis.call('HMGET', profileKey, 'count', 'sum')
local count = profile[1] or '0'
local sum = profile[2] or '0'
local known = 0
if device ~= '' then
  known = redis.call('SISMEMBER', devicesKey, device)
end

local added = redis.call('ZADD', windowKey, ts, txId)
redis.call('ZREMRANGEBYSCORE', windowKey, '-inf', '(' .. (ts - maxWindow))
redis.call('PEXPIRE', windowKey, maxWindow)

if added == 1 then
  redis.call('HINCRBY', profileKey, 'count', 1)
  redis.call('HINCRBYFLOAT', profileKey, 'sum', amount)
  redis.call('EXPIRE', profileKey, profileTtl)
  if device ~= '' then
    redis.call('SADD', devicesKey, device)
    redis.call('EXPIRE', devicesKey, profileTtl)
  end
end

local window = redis.call('ZRANGEBYSCORE', windowKey, ts - maxWindow, '+inf', 'WITHSCORES')
local timestamps = {}
for i = 2, #window, 2 do
  table.insert(timestamps, window[i])
end
return {timestamps, count, sum, known}
