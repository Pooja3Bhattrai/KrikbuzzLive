package com.krikbuzz.auth;

import com.krikbuzz.user.UserResponse;

public record AuthResponse(String token, UserResponse user) { }
