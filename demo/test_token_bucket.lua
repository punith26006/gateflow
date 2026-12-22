-- The smoke runner inserts the unchanged production script inside acquire().
local now = 1000
local tokens, updated, ttl
local KEYS = {'fixture'}
local ARGV = {'2', '4'}
local redis = {
    call = function(name, key, first, second, third, fourth)
        if name == 'TIME' then
            return {tostring(math.floor(now / 1000)), tostring((now % 1000) * 1000)}
        elseif name == 'HMGET' then
            return {tokens or false, updated or false}
        elseif name == 'HSET' then
            assert(first == 'tokens' and third == 'updated_ms')
            tokens, updated = second, fourth
        elseif name == 'PEXPIRE' then
            ttl = first
        else
            error('unknown fixture command')
        end
    end
}

local function acquire()
    -- INSERT TOKEN BUCKET SCRIPT
end

assert(acquire() == 0 and tokens == 1000 and ttl == 250, 'first debit and time-to-full TTL')
assert(acquire() == 0 and tokens == 0 and ttl == 500, 'second debit')
assert(acquire() == 250 and tokens == 0, 'same millisecond denial')
now = 1249
assert(acquire() == 1 and tokens == 996, 'one millisecond before refill boundary')
now = 1250
assert(acquire() == 0 and tokens == 0, 'refill boundary')
now = 1200
assert(acquire() == 300 and updated == 1250 and ttl == 550, 'backward clock does not mint tokens')
now = 1000000
assert(acquire() == 0 and tokens == 1000, 'long idle cannot accumulate above capacity')
assert(acquire() == 0 and acquire() == 250, 'long-idle burst is capped')
return 'Lua fixtures passed (debit, boundary, TTL, rollback, and refill cap).'
