local now = 1000
local KEYS = {'fixture'}
local ARGV = {'2', '1000', 'a'}
local items = {}
local ttl
local redis = {
    call = function(name, key, a, b, c)
        if name == 'TIME' then
            return {tostring(math.floor(now / 1000)), tostring((now % 1000) * 1000)}
        elseif name == 'ZREVRANGE' then
            return items[#items] or {}
        elseif name == 'ZRANGE' then
            return items[1] or {}
        elseif name == 'ZREMRANGEBYSCORE' then
            while items[1] and items[1][2] <= b do table.remove(items, 1) end
        elseif name == 'ZCARD' then
            return #items
        elseif name == 'ZADD' then
            items[#items + 1] = {b, a}
        elseif name == 'PEXPIRE' then
            ttl = a
        else
            error('unknown command')
        end
    end
}

local function acquire()
    -- INSERT SLIDING WINDOW SCRIPT
end

assert(acquire() == 0 and #items == 1 and ttl == 1000)
ARGV[3] = 'b'
assert(acquire() == 0 and #items == 2)
ARGV[3] = 'c'
assert(acquire() == 1000 and #items == 2)
now = 1999
assert(acquire() == 1 and #items == 2)
now = 2000
assert(acquire() == 0 and #items == 1)
now = 1800
ARGV[3] = 'd'
assert(acquire() == 0 and ttl == 1200 and items[2][2] == 2000)
assert(acquire() == 1200 and #items == 2)
return 'Sliding-window fixtures passed (same timestamp, boundary, cap, TTL, and clock rollback).'
