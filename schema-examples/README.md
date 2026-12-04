# CAZKA Core Service — AWS IoT Core MQTT Schemas & Enum Reference

This directory documents all AWS IoT Core MQTT topic schemas consumed (subscriber) and published (publisher) by `core-service`, along with all allowed enum values per CAZKA General & Engineering PRD v1.1 (Section 12.4) and Core Service PRD v0.1.

- **All JSON Examples**: [`mqtt-schemas.json`](./mqtt-schemas.json)
- **Transport Adapter**: `com.cazka.core.integration.device.AwsIotMqttDeviceMessagingAdapter`
- **Protocol**: MQTT over mTLS X.509 (`TLSv1.2`, port `8883`)

---

## 1. Topic Catalog Summary

| MQTT ID | Role in Core | Topic Pattern | Subscription Wildcard | QoS | Retained | Purpose |
| :--- | :--- | :--- | :--- | :---: | :---: | :--- |
| **MQTT-01** | Subscriber (Consume) | `chargelocker/v1/up/{deviceId}/tap` | `chargelocker/v1/up/+/tap` | `1` | `false` | RFID tap intake (`TAP_IN` / `TAP_OUT` inferred by Session context) |
| **MQTT-02** | Subscriber (Consume) | `chargelocker/v1/up/{deviceId}/hardware-state` | `chargelocker/v1/up/+/hardware-state` | `1` | `true` | Physical door/lock/relay state and initial energy meter baseline |
| **MQTT-03** | Subscriber (Consume) | `chargelocker/v1/up/{deviceId}/telemetry` | `chargelocker/v1/up/+/telemetry` | `0` | `false` | Periodic electrical telemetry forwarded to `telemetry-service` |
| **MQTT-04** | Publisher (Produce) | `chargelocker/v1/down/{deviceId}/command` | *(ESP32 subscribes)* | `1` | `false` | Actuator/session/admin commands sent to ESP32 |
| **MQTT-05** | Publisher (Produce) | `chargelocker/v1/down/{deviceId}/display` | *(ESP32 subscribes)* | `1` | `true` | LCD/screen status, guidance, rejection, and Tap Out receipt |

> **Topic `{deviceId}` Rule (Uplink)**: Core accepts both `{uuid}` and `cazka-esp32-{uuid}` (AWS IoT Thing Name prefix) in uplink topics. If `deviceId` is also present in the JSON payload, it must match the topic `{deviceId}` or the message is rejected (`ERR_DEVICE_ID_MISMATCH`).

---

## 2. Schema Field Contracts

### MQTT-01 — Tap Event (`TapEventRequest`)
| Field | Type | Required | Validation / Notes |
| :--- | :--- | :---: | :--- |
| `deviceId` | UUID string | Optional | Auto-populated from topic; must match topic `{deviceId}` if present |
| `cardUidHash` | String | **Yes** | `@NotBlank`, max `128` chars. SHA-256 hash only (never raw RFID UID) |
| `idempotencyKey` | String | **Yes** | `@NotBlank`, max `100` chars. Deduplicates QoS 1 redeliveries |
| `currentEnergyWh` | Number (`BigDecimal`) | Conditional | Ignored as baseline on `TAP_IN`; **required** (`>= initialMeterWh`) on `TAP_OUT` |
| `occurredAt` | ISO-8601 UTC Instant | Optional | Defaults to server UTC clock if omitted |

### MQTT-02 — Hardware State Event (`HardwareStateEventRequest`)
| Field | Type | Required | Validation / Notes |
| :--- | :--- | :---: | :--- |
| `deviceId` | UUID string | Optional | Auto-populated from topic; must match topic `{deviceId}` if present |
| `doorState` | String (`DoorState`) | **Yes** | `@NotBlank`. See `DoorState` enum below |
| `lockState` | String (`LockState`) | **Yes** | `@NotBlank`. See `LockState` enum below |
| `relayState` | String (`RelayState`) | **Yes** | `@NotBlank`. See `RelayState` enum below |
| `triggerEvent` | String (`HardwareTriggerEvent`) | Optional | See `HardwareTriggerEvent` enum below |
| `initialMeterWh` | Number (`BigDecimal`) | Optional | Initial energy meter baseline taken after relay is physically `ON` |
| `occurredAt` | ISO-8601 UTC Instant | Optional | Defaults to server UTC clock if omitted |

### MQTT-03 — Telemetry Event (`TelemetryEventRequest`)
| Field | Type | Required | Validation / Notes |
| :--- | :--- | :---: | :--- |
| `deviceId` | UUID string | Optional | Auto-populated from topic; must match topic `{deviceId}` if present |
| `sessionId` | UUID string | Optional | Active charging session UUID when available |
| `voltageV` | Number (`BigDecimal`) | **Yes** | `@NotNull`, `>= 0.00` |
| `currentA` | Number (`BigDecimal`) | **Yes** | `@NotNull`, `>= 0.000` |
| `powerW` | Number (`BigDecimal`) | **Yes** | `@NotNull`, `>= 0.00` |
| `energyWh` | Number (`BigDecimal`) | **Yes** | `@NotNull`, `>= 0.00` |
| `readingType` | String (`TelemetryReadingType`) | Optional | Defaults to `"PERIODIC"` if omitted |
| `recordedAt` | ISO-8601 UTC Instant | Optional | Defaults to server UTC clock if omitted |

### MQTT-04 — Command Payload (Published by Core)
| Field | Type | Always Present | Notes |
| :--- | :--- | :---: | :--- |
| `commandId` | String | Yes | Generated ID (`cmd-<8-hex-chars>`) |
| `deviceId` | UUID string | Yes | Target ESP32 device UUID |
| `action` | String (`CommandAction`) | Yes | See `CommandAction` enum below |
| `timestamp` | ISO-8601 UTC Instant | Yes | Publish timestamp (UTC) |
| `metadata` | JSON Object | When non-empty | Action-specific metadata (`sessionId`, `lockerId`, `actorUserId`) |

### MQTT-05 — Display Payload (Published by Core)
| Field | Type | Always Present | Notes |
| :--- | :--- | :---: | :--- |
| `deviceId` | UUID string | Yes | Target ESP32 device UUID |
| `screenType` | String (`DisplayScreenType`) | Yes | See `DisplayScreenType` enum below |
| `title` | String | Yes | Primary header shown on ESP32 display |
| `message` | String | Yes | Body/detail text shown on ESP32 display |
| `timestamp` | ISO-8601 UTC Instant | Yes | Publish timestamp (UTC) |
| `data` | JSON Object | When non-empty | Receipt breakdown (`TAP_OUT_SUMMARY`), shortfall (`ERROR_MESSAGE`), `sessionId`, or `commandId` |

---

## 3. Complete Enum Catalog Across All Schemas

### 3.1 `CommandAction` (MQTT-04 `action`)
Defined in `com.cazka.core.tap.domain.CommandAction`:

| Enum Value | Trigger | Metadata Keys | Expected ESP32 Behavior |
| :--- | :--- | :--- | :--- |
| `START_SESSION` | Tap In succeeded | `sessionId`, `lockerId` | Unlock solenoid so user inserts phone; keep relay `OFF` until door closes & locks locally |
| `STOP_SESSION` | Tap Out paid & completed | `sessionId`, `lockerId` | Turn relay `OFF` and unlock solenoid so user retrieves phone |
| `ADMIN_UNLOCK` | `API-CORE-01` manual unlock | `lockerId`, `actorUserId` | Immediately turn relay `OFF` and unlock solenoid |
| `SET_OUT_OF_SERVICE` | `API-CORE-02` status = `OUT_OF_SERVICE` | `lockerId` | Enter maintenance/out-of-service mode and block local usage |
| `SET_ACTIVE` | `API-CORE-02` status = `ACTIVE` | `lockerId` | Return locker to normal operational mode |

### 3.2 `DisplayScreenType` (MQTT-05 `screenType`)
Defined in `com.cazka.core.tap.domain.DisplayScreenType`:

| Enum Value | Used When | Typical `data` Fields |
| :--- | :--- | :--- |
| `IDLE_AVAILABLE` | Locker ready (after `ADMIN_UNLOCK` or `SET_ACTIVE`) | `commandId` (on manual unlock) or omitted |
| `CHARGING_IN_PROGRESS` | Tap In succeeded; guiding user to insert phone & close door | `sessionId` |
| `TAP_OUT_SUMMARY` | Tap Out succeeded; shows billing receipt | `sessionId`, `durationSeconds`, `totalEnergyWh`, `baseCostRp`, `rentalCostRp`, `energyCostRp`, `totalCostRp`, `remainingBalanceRp` |
| `ERROR_MESSAGE` | Any tap rejection, insufficient balance, invalid energy meter, or unavailable tariff | `requiredAmountRp`, `shortfallAmountRp` (on Tap Out insufficient balance) or omitted |
| `OUT_OF_SERVICE` | Locker placed into maintenance (`API-CORE-02`) | Omitted |

### 3.3 `TapType` (Inferred internally from Session Context — NOT sent in MQTT-01)
Defined in `com.cazka.core.tap.domain.TapType`:

| Enum Value | Description |
| :--- | :--- |
| `TAP_IN` | RFID tap starting a new charging session on an available locker |
| `TAP_OUT` | RFID tap by the active session owner to calculate bill, pay, and unlock |

### 3.4 `TapResultCode` (Tap Processing & Rejection Outcomes)
Used in tap event logging (`SessionPort.recordTapEvent`), `TapEventOutcomeResponse.resultCode`, and MQTT-05 `ERROR_MESSAGE`:

| Enum Value | Meaning |
| :--- | :--- |
| `SUCCESS` | Tap In or Tap Out orchestration succeeded |
| `REJECTED_UNREGISTERED_CARD` | Card UID hash is not registered in Card Service |
| `REJECTED_CARD_BLOCKED` | Card is blocked/inactive |
| `REJECTED_LOW_BALANCE` | Tap In balance below tariff minimum, or Tap Out balance insufficient for total bill |
| `REJECTED_DEBOUNCE_TAP` | Repeated tap within debounce window |
| `REJECTED_HAS_ACTIVE_SESSION` | Card already owns an active session on another locker |
| `REJECTED_NOT_OWNER` | Card tapped on an occupied locker is not the session owner |
| `REJECTED_LOCKER_OCCUPIED` | Locker is currently occupied |
| `REJECTED_LOCKER_OOS` | Locker is `OUT_OF_SERVICE` |
| `REJECTED_DEVICE_REVOKED` | Device certificate/registration is `REVOKED` (no command/display published) |

Additional Core operational error codes returned on tap failure:
- `ERR_UNKNOWN_DEVICE` — Device UUID not found in Device Registry
- `ERR_TARIFF_UNAVAILABLE` — Active tariff missing or Billing Service unavailable
- `ERR_ACTIVE_SESSION_MISSING` — Session context indicated `TAP_OUT` without an `activeSession` payload
- `ERR_INVALID_ENERGY_METER` — `initialMeterWh` or `currentEnergyWh` missing, or `finalMeterWh < initialMeterWh`

### 3.5 `HardwareTriggerEvent` (MQTT-02 `triggerEvent`)
| Enum Value | Description |
| :--- | :--- |
| `INITIAL_BOOT` | ESP32 booted or rebooted (relay must start `OFF`) |
| `DOOR_OPENED` | Door reed/limit sensor transitioned to `OPEN` (local firmware forces relay `OFF`) |
| `DOOR_CLOSED` | Door sensor transitioned to `CLOSED` |
| `LOCK_CHANGED` | Solenoid/lock sensor changed between `LOCKED` and `UNLOCKED` |
| `RELAY_CHANGED` | Charging relay changed between `ON` and `OFF` (with `initialMeterWh` captured on `ON`) |

### 3.6 Physical Sensor State Values (MQTT-02 `doorState`, `lockState`, `relayState`)
| Field | Allowed Values |
| :--- | :--- |
| `doorState` | `OPEN`, `CLOSED` |
| `lockState` | `LOCKED`, `UNLOCKED` |
| `relayState` | `ON`, `OFF` |

### 3.7 `TelemetryReadingType` (MQTT-03 `readingType`)
| Value | Description |
| :--- | :--- |
| `PERIODIC` | Default periodic electrical power/energy snapshot (used when field is omitted) |
| `INITIAL_BASELINE` | Baseline reading captured when charging relay turns `ON` |
| `FINAL_SNAPSHOT` | Final meter snapshot captured on session termination |

### 3.8 Cross-Service Context Enums Referenced by Core
| Enum | Allowed Values | Where Used |
| :--- | :--- | :--- |
| `LockerAdminStatus` | `ACTIVE`, `OUT_OF_SERVICE` | `API-CORE-02`, Registry context, triggers `SET_ACTIVE` / `SET_OUT_OF_SERVICE` |
| `DeviceStatus` | `ACTIVE`, `REVOKED` (plus provisioning states in Registry) | Registry device validation on MQTT-01/02 & `API-CORE-01` |
| `SessionStatus` | `ACTIVE`, `COMPLETED`, `CANCELLED_TIMEOUT`, `FORCE_CLOSED_ADMIN` | Session context & Billing calculation (`COMPLETED`) |
| `UserRole` | `OWNER`, `OPERATOR` | JWT RBAC for `API-CORE-01` & `API-CORE-02` |

---

## 4. Prohibited / Deprecated Values (Do NOT Use)

Per CAZKA General & Engineering PRD v1.1 and Core Service PRD v0.1, the following legacy concepts and enum values are **strictly disallowed** across all MQTT payloads and schemas:
- `TOPUP` / automatic `REFUND`
- `FULL_BATTERY` / `NO_LOAD`
- Threshold-based relay cut-off fields (`minCurrentThreshold`, `isBelowThreshold`)
- Overtime fee or maximum daily fee billing fields
- Raw RFID UID in any MQTT topic, payload, or log (always use SHA-256 `cardUidHash`)
