
local windowKey, profileKey, devicesKey = KEYS[1], KEYS[2], KEYS[3]
local txId = ARGV[1]
local ts = tonumber(ARGV[2])
local maxWindow = tonumber(ARGV[3])
local amount = ARGV[4]
local device = ARGV[5]
local profileTtl = tonumber(ARGV[6])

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
