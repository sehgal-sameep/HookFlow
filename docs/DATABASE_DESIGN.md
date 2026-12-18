# Database foundation

Flyway records migration history in public.flyway_schema_history. V1 creates the hookflow schema for application tables. Future migrations should qualify their table names and run through Flyway. Tenant-owned tables and constraints begin in Phase 2.