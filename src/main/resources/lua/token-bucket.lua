-- Store integer milli-tokens so one millisecond refills refill_per_second units.
-- Return zero for a debit or the minimum wait in milliseconds for one token.
local capacity = tonumber(ARGV[1]) * 1000
local refill = tonumber(ARGV[2])
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local state = redis.call('HMGET', KEYS[1], 'tokens', 'updated_ms')
local previous = tonumber(state[2]) or now
local updated = math.max(previous, now)
local missing = math.max(0, capacity - (tonumber(state[1]) or capacity))
local elapsed = math.min(updated - previous, math.ceil(missing / refill))
local tokens = math.min(capacity, capacity - missing + elapsed * refill)

local retry = 0
if tokens >= 1000 then
    tokens = tokens - 1000
else
    retry = (updated - now) + math.ceil((1000 - tokens) / refill)
end

-- A missing key creates a full bucket, so expiry must wait until it would refill.
redis.call('HSET', KEYS[1], 'tokens', tokens, 'updated_ms', updated)
local ttl = (updated - now) + math.max(1, math.ceil((capacity - tokens) / refill))
redis.call('PEXPIRE', KEYS[1], ttl)
return retry
