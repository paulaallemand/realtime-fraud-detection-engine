-- Token bucket atômico no Redis.
-- O balde tem capacidade C e recebe R fichas por segundo; cada requisição gasta uma.
-- Permite rajadas curtas até C e limita a média a R.
-- Roda inteiro no Redis (um script Lua é atômico), então vale para todas as instâncias:
-- um balde em memória local deixaria passar N vezes o limite com N instâncias.
--
-- KEYS[1] = chave do balde
-- ARGV[1] = capacidade, ARGV[2] = fichas por segundo, ARGV[3] = agora em milissegundos
-- Retorna {permitido (1/0), milissegundos até haver uma ficha}

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local rate = tonumber(ARGV[2])
local now = tonumber(ARGV[3])

local state = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(state[1])
local ts = tonumber(state[2])
if tokens == nil then
  tokens = capacity
  ts = now
end

-- Reabastece proporcionalmente ao tempo decorrido, sem passar da capacidade.
local elapsed = math.max(0, now - ts)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)

local allowed = 0
local wait = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
else
  wait = math.ceil((1 - tokens) * 1000 / rate)
end

redis.call('HSET', key, 'tokens', tokens, 'ts', now)
-- Expira o balde ocioso: tempo para encher do zero, mais folga.
redis.call('PEXPIRE', key, math.ceil(capacity * 1000 / rate) + 1000)
return {allowed, wait}
