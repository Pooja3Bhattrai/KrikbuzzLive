-- Takes one place in every counter, or in none. Redis runs a script without letting any other command in between, so
-- simultaneous requests on different servers cannot all see the same free place.
-- KEYS: one sorted set per counter, holding the time of each attempt that still counts.
-- ARGV: the attempt's id, then max and window (ms) for each key.
-- Returns 0 when allowed, otherwise how many ms to wait.
local time = redis.call('TIME') -- Redis' own clock, because the servers' clocks differ
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local wait = 0
for i, key in ipairs(KEYS) do
  local max, window = tonumber(ARGV[2 * i]), tonumber(ARGV[2 * i + 1])
  redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window) -- forget attempts older than the window
  if redis.call('ZCARD', key) >= max then
    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
    wait = math.max(wait, tonumber(oldest[2]) + window - now) -- a place is free when the oldest one expires
  end
end
if wait > 0 then
  return wait -- refused attempts are not stored, so hammering does not make the wait longer
end
for i, key in ipairs(KEYS) do
  redis.call('ZADD', key, now, ARGV[1])
  redis.call('PEXPIRE', key, ARGV[2 * i + 1])
end
return 0
