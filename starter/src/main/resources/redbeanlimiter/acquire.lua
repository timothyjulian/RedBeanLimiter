local key = KEYS[1]
local permits = ARGV[1]
local count = redis.call('GET', key)

if not count then
    redis.call('SET', key, '1', 'PX', ARGV[2])
    return 0
end

local ttl = redis.call('PTTL', key)
if ttl < 0 then
    return redis.error_reply('Rate limit counter is missing its expiration')
end

if count ~= '0' and not string.match(count, '^[1-9][0-9]*$') then
    return redis.error_reply('Rate limit counter is not a nonnegative integer')
end

-- Redis counters are decimal strings. Compare without converting 64-bit integers to Lua numbers.
if #count > #permits or (#count == #permits and count >= permits) then
    return math.max(1, ttl)
end

redis.call('INCR', key)
return 0
