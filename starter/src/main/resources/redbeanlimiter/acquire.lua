local key = KEYS[1]
local permits = tonumber(ARGV[1])
local count = redis.call('GET', key)

if not count then
    redis.call('SET', key, '1', 'PX', ARGV[2])
    return 0
end

local ttl = redis.call('PTTL', key)
if ttl < 0 then
    return redis.error_reply('Rate limit counter is missing its expiration')
end

if tonumber(count) >= permits then
    return math.max(1, ttl)
end

redis.call('INCR', key)
return 0
