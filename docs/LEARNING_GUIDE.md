# Learning guide

## Phase 1: authentication

**Authentication** asks "who are you?" (failure: 401). **Authorization** asks "may you do this?" (failure: 403).

### Read the code in this order

1. `SignupRequest`: what a client may send. There is no `role` field.
2. `AuthController` to `AuthService.signup` to `createUser`: the write path.
3. `V1__users.sql`: the rule that survives a race.
4. `TokenService.issue`: what goes in a token.
5. `SecurityConfig`: how every later request is checked.
6. `GlobalExceptionHandler`: how failures become responses.

### Signup, step by step

1. `@Valid` checks the body. A failure becomes a 400 before our code runs.
2. The email is trimmed and lowercased, so `Fan@X.com` and `fan@x.com` are one account.
3. BCrypt hashes the password with a random salt. It is slow on purpose: about 0.1 s is nothing for one login and ruinous
   for someone trying billions of guesses against a stolen table.
4. `saveAndFlush` runs the INSERT immediately. A duplicate violates `uq_users_email` and becomes a 409.
5. A token is signed and returned.

### An authenticated request, step by step

1. `BearerTokenAuthenticationFilter` takes the token from the `Authorization` header.
2. `JwtDecoder` recomputes the HMAC signature with our secret, then checks expiry and issuer.
3. The `roles` claim becomes the authority `ROLE_ADMIN` or `ROLE_FAN` in the `SecurityContext`, for this request only.
4. `AuthorizationFilter` compares it with the rules in `SecurityConfig`.
5. Only then does the request reach a controller.

A JWT is **signed, not encrypted**. Anyone can read it, so nothing secret goes in it. Editing it breaks the signature;
`TokenServiceTest.rejectsTokenWhoseRoleWasEdited` does exactly that.

### Known limits

- A token cannot be revoked before it expires, so logout only deletes it on the client. The usual fix is short access tokens
  plus revocable refresh tokens.
- A changed role takes effect at the next login.
- Signup reveals whether an email is registered. Hiding that needs email verification.
- Login has no attempt limit yet. It arrives with the Redis rate limiter in Phase 5.

### Rebuild it yourself

Without looking, write `createUser` and `login` from an empty class, then compare. The two things most people miss are the
duplicate-email race and the password check for unknown emails.
