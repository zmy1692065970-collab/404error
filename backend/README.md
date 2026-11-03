# Campus Trade Backend

Spring Boot 3.3.5 / Java 17 service for the campus second-hand marketplace.

## Run locally

```powershell
mvn spring-boot:run
```

The default `demo` profile uses an in-memory H2 database and seeds these accounts:

- `90000001` / `admin123` (administrator)
- `90000002` / `audit123` (auditor)
- `20230001` / `demo123` (seller)
- `20230002` / `demo123` (buyer)

Use `--spring.profiles.active=mysql` with `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` to connect to MySQL. The original `database/init_schema.sql` remains the source schema; Hibernate `update` adds the demo application's password and role columns when required.

All responses use `{code,message,data}`. Authenticated calls send `Authorization: Bearer <token>` from `/api/auth/login`.
