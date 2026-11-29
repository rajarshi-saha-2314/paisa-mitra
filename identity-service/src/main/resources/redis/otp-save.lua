-- Store a fresh OTP, replacing any previous one for the same customer/purpose/reference.
-- KEYS[1] = OTP hash key      (holds mac + attempts; expires with the OTP)
-- KEYS[2] = OTP state key     (ISSUED/USED/LOCKED; outlives the OTP so verify can explain failures)
-- ARGV[1] = HMAC of the OTP, ARGV[2] = OTP TTL in ms, ARGV[3] = state TTL in ms
redis.call('DEL', KEYS[1])
redis.call('HSET', KEYS[1], 'mac', ARGV[1], 'attempts', 0)
redis.call('PEXPIRE', KEYS[1], ARGV[2])
redis.call('SET', KEYS[2], 'ISSUED', 'PX', ARGV[3])
return 1
