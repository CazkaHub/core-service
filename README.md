# CAZKA Core Service (`core-service`)

Backend orchestration service (port `8086`) for CAZKA Phone Charging Smart Station.

## Responsibilities
- Orchestrates RFID Tap In and Tap Out workflows across `device-registry-service`, `session-service`, `billing-service`, `card-service`, `telemetry-service`, and `analytics-service`.
- Exposes `API-CORE-01` (`POST /api/v1/lockers/{lockerId}/manual-unlock`) and `API-CORE-02` (`PATCH /api/v1/lockers/{lockerId}/service-status`) for authenticated `OWNER` / `OPERATOR` users.
- Exposes internal IoT bridge endpoints (`/internal/v1/iot/tap`, `/internal/v1/iot/hardware-state`, `/internal/v1/iot/telemetry`) for MQTT-01/02/03 intake, and publishes MQTT-04 (`command`) & MQTT-05 (`display`) via `DeviceMessagingPort`.
- Stateless: owns **zero** PostgreSQL tables and performs zero direct database queries.

## Build & Verify
```powershell
.\mvnw.cmd spotless:apply clean verify "-Dmaven.compiler.release=23"
```
