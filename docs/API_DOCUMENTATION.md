# API

This lists what is implemented now. The live version is at `/swagger-ui.html`, and the raw OpenAPI at `/v3/api-docs`.

| Method and path | Access | Success |
|---|---|---|
| `GET /api/health` | Public | 200 `{"status":"ok"}` |
| `GET /actuator/health/readiness` | Public | 200 `UP`, or 503 when the database is down |
| `POST /api/auth/signup` | Public | 201 `{token, user}` |
| `POST /api/auth/login` | Public | 200 `{token, user}` |
| `GET /api/me` | Signed in | 200 `{id, email, name, role}` |

Send the token as `Authorization: Bearer <token>`. It is valid for 2 hours.

Signup needs `email`, `password` (8 to 72 characters, at most 72 bytes) and `name` (up to 60). A `role` field is ignored.

`POST /api/matches/{id}/simulate` is already restricted to ADMIN, but the endpoint itself arrives in Phase 2, so an admin
currently gets 404.

## Errors

Errors use RFC 9457 problem JSON. Validation errors add an `errors` object keyed by field.

    {"type":"about:blank","title":"Conflict","status":409,"detail":"That email is already registered","instance":"/api/auth/signup"}

| Status | Meaning |
|---|---|
| 400 | Invalid input |
| 401 | No valid token, or incorrect email or password |
| 403 | Signed in, but not allowed |
| 409 | Email already registered |
| 503 | Database unavailable; retry after the `Retry-After` seconds |
