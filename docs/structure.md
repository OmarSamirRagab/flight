# Code structure

Every feature (business area) is one package with the same sub-packages. Infrastructure packages
(`config`, `error`, `security`, `web`, `jdbc`, `json`) keep their own shape.

```
com.odeysys.<module>.<feature>
├── controller/   @RestController classes: HTTP only (paths, params, status codes). Call services, never repositories
│                 or JdbcClient.
├── dto/          request/response types of the API, ONE public type per file. Field order is the JSON order the
│                 legacy frontend expects: never reorder record components.
├── service/      business logic and transactions (@Transactional lives here). Calls repositories and clients.
├── repository/   ALL database access: every JdbcClient / JPA query of the feature, SQL text unchanged from the port.
│                 Classes are named <Something>Repository. Row records used only by a repository stay inside it.
├── model/        domain types that are not API DTOs (entities, value objects, session user, rules).
├── enums/        enums of the feature, when it has any.
└── client/       calls to external systems (payment gateways, NDC services), when the feature has any.
```

Rules

- A controller never contains SQL and never injects `JdbcClient` or a repository.
- A service never contains SQL; it asks a repository.
- A repository contains no business rules beyond mapping rows.
- Types shared by several features live in `odeysys-common` (or the feature that owns them) and are imported, not copied.
- Tests mirror the package of the class they test.

Modules

- `odeysys-common`: shared features (`flight`, `otp`, `user`, `messaging`, `settings`, ...) and infrastructure.
- `odeysys-portal`: the agent portal's features; it depends on `odeysys-common`.
- `odeysys-admin`: the admin app's features, same layout; it depends on `odeysys-common`.
