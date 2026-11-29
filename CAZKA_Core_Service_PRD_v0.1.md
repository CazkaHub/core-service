---
document_id: CAZKA-PRD-CORE-001
title: CAZKA Core Service Product Requirements Document
version: "0.1"
status: draft_for_review
language: id-ID
last_updated: 2026-11-22
parent_document:
  document_id: CAZKA-PRD-GEN-ENG-001
  version: "1.1"
related_documents:
  - CAZKA_Individual_Repository_PRD_Template_v0.8.md
related_artifacts:
  - CAZKA_ERD_v0.4.dbml
repository: core-service
service: Core Service
port: 8086
runtime_environment: development
audience:
  - CAZKA project team
  - Backend developers
  - Frontend developers
  - Device/firmware developers
  - Integration-test contributors
  - AI assistants and coding agents
---

# CAZKA — Core Service PRD

> Dokumen ini mendefinisikan tanggung jawab Core Service sebagai orchestrator alur operasional CAZKA. Core menerima event tap, menentukan tindakan TAP_IN/TAP_OUT dari konteks loker dan sesi, mengoordinasikan domain services, serta mengatur penerbitan command/display untuk ESP32. Core bukan pemilik data kartu, saldo, tarif, sesi, perangkat, telemetry, atau analytics.

## Instruksi untuk Kontributor dan AI

1. General & Engineering PRD v1.1 adalah baseline induk untuk produk dan engineering CAZKA.
2. Pertahankan API ID, MQTT ID, path, method, role, envelope response, enum, nama field, dan business rules yang sudah disepakati.
3. Jangan membaca atau menulis tabel milik service lain secara langsung, meskipun seluruh tabel berada dalam satu database PostgreSQL `cazka`.
4. Core tidak boleh menghitung saldo, mengurangi saldo, menyimpan wallet ledger, mengubah record charging session secara langsung, atau menjadi pemilik status administratif locker/device.
5. Semua Java request/response DTO harus menggunakan Java class biasa, bukan `record`. Jangan mengembalikan JPA Entity sebagai response API.
6. Konfigurasi menggunakan YAML melalui Spring Cloud Config Client. Secret diterima dari Spring Cloud Config; Core tidak mengambil secret langsung dari AWS Secrets Manager dan tidak memakai secret injection terpisah.
7. Logging wajib menggunakan Logback + SLF4J dengan structured JSON dan MDC. Jangan log raw card UID, credential, JWT, private key, atau seluruh payload tanpa redaction.
8. Database migration dilakukan manual SQL hanya untuk tabel yang dimiliki repository. Core pada desain saat ini tidak memiliki tabel bisnis sendiri sehingga tidak membuat migration bisnis.
9. Jangan menghidupkan kembali TOPUP, REFUND otomatis, FULL_BATTERY, NO_LOAD, overtime fee, maximum daily fee, maupun threshold-based relay control.
10. Kontrak internal yang belum tersedia harus ditandai `PENDING`; jangan membuat endpoint ID atau payload final secara sepihak.
11. Dokumen ini tidak mendefinisikan CI/CD maupun deployment.

## Status Keputusan

| Status | Makna |
|---|---|
| `DISETUJUI` | Sudah ditetapkan oleh General & Engineering PRD atau keputusan eksplisit pemilik proyek. |
| `PROPOSAL DISETUJUI` | Rekomendasi engineering sudah disetujui sebagai standar. |
| `PENDING` | Belum ada kontrak/keputusan final; jangan diasumsikan. |
| `NOT APPLICABLE` | Tidak relevan bagi Core Service; alasannya dijelaskan. |
| `OUT OF SCOPE` | Bukan tanggung jawab Core atau bukan fitur prototype. |

---

# 1. Kontrol Dokumen dan Riwayat Versi

| Atribut | Nilai |
|---|---|
| Nama dokumen | Core Service PRD |
| Document ID | `CAZKA-PRD-CORE-001` |
| Repository | `core-service` |
| Service | Core Service |
| Versi | `0.1` |
| Status | Draft for Review |
| Parent document | General & Engineering PRD v1.1 |
| ERD baseline | CAZKA ERD v0.4 |
| Individual PRD template | v0.8 |
| Port runtime lokal | `8086` |
| Runtime environment | `development` |
| Pemilik | Tim proyek CAZKA |
| Format | Markdown |

### 1.1 Riwayat Versi

| Versi | Tanggal | Perubahan | Status |
|---|---|---|---|
| 0.1 | 22 Nov 2026 | Draft pertama Core Service berdasarkan General & Engineering PRD v1.1, API Schema, ERD v0.4, Enum Catalog, dan MQTT Catalog. | Draft for Review |

# 2. Referensi dan Source Artifacts

| Artefak | Versi/ID | Bagian yang digunakan | Catatan konsistensi |
|---|---|---|---|
| General & Engineering PRD | v1.1 | Repository boundary, alur Tap In/Tap Out, business rules, engineering convention, runtime, security, dan testing. | Parent baseline. |
| API Schema | `Teks yang ditempel (1).txt` | `API-CORE-01`, `API-CORE-02`, `INT-REG-01`, `INT-SES-01..03`, `INT-BIL-01`, `INT-CRD-01..02`, `INT-ANL-01`. | Route/method/role yang sudah tersedia dipertahankan. Beberapa operasi internal yang dibutuhkan orchestration belum memiliki kontrak lengkap. |
| ERD | `CAZKA_ERD_v0.4.dbml` | Logical ownership tabel lintas service dan field relasi yang dipakai Core melalui kontrak. | Core tidak memiliki `TableGroup` atau tabel bisnis sendiri. |
| ERD Review Notes | `CAZKA_ERD_v0.4_Review_Notes.md` | Single database `cazka`, logical ownership, dan larangan FK/akses lintas-service. | Core tidak boleh query tabel domain lain secara langsung. |
| Enum Catalog | `Markdown yang ditempel (1)(1).md` | `UserRole`, `LockerAdminStatus`, `DeviceStatus`, `SessionStatus`, `TapType`, `TapResultCode`, `HardwareTriggerEvent`, `CommandAction`, `DisplayScreenType`. | Nilai lama yang terkait TOPUP/FULL_BATTERY/NO_LOAD tidak digunakan. `CANCELLED_TIMEOUT` adalah tambahan berdasarkan baseline terbaru. |
| MQTT Catalog | MQTT-01 sampai MQTT-05 pada General & Engineering PRD v1.1 Section 12.4. | Tap input, hardware state, command, display. | Topic/QoS/retained tidak boleh diubah oleh PRD ini. |
| Auth Service PRD | v0.8 | Role dan konteks autentikasi OWNER/OPERATOR. | Core tidak memiliki tabel user atau lifecycle token. |
| Billing Service PRD | v0.1 | Tarif global dan billing responsibility. | Kontrak kalkulasi final masih perlu diselaraskan. |
| Card Service PRD | v0.1 | Validasi kartu, minimum balance, atomic charge, ledger, idempotency. | Core mengorkestrasi, Card Service yang melakukan debit. |

# 3. Component Overview

Core Service adalah backend orchestration service yang mengoordinasikan proses bisnis yang melibatkan ESP32 dan domain microservices CAZKA. Core menjadi pemroses utama event tap dari perangkat untuk menentukan apakah event merupakan TAP_IN atau TAP_OUT berdasarkan konteks locker/session, menjalankan validasi lintas-service, serta meneruskan hasil kepada device melalui MQTT display/command.

Core juga menyediakan endpoint operasional untuk manual unlock/force close dan perubahan status service locker. Meskipun endpoint tersebut berada pada Core Service, data master locker tetap dimiliki Device Registry Service dan data session tetap dimiliki Session Service.

## 3.1 Tujuan

1. Menyatukan urutan orkestrasi Tap In dan Tap Out tanpa mengambil alih business data ownership service lain.
2. Menjamin event tap divalidasi terhadap device, station, locker, kartu, session, dan tarif yang relevan.
3. Menentukan `TAP_IN` atau `TAP_OUT` berdasarkan context, bukan menambahkan field `tapType` baru pada MQTT-01.
4. Mengoordinasikan start session, calculation, charge, completion, command, dan display dengan idempotency serta error handling.
5. Menyediakan manual unlock/force close dan perubahan status service locker melalui API yang sudah ada.
6. Menjaga bahwa status fisik berasal dari hardware state sensor, bukan dari asumsi bahwa publish command berarti actuator berhasil.

## 3.2 Konsumen dan Provider

| Komponen | Relasi dengan Core | Keterangan |
|---|---|---|
| `cazka-esp32` melalui AWS IoT Core | Event provider / command consumer | Mengirim tap dan hardware state; menerima command dan display. |
| `api-gateway` | Public API edge | Meneruskan API-CORE-01 dan API-CORE-02. |
| `device-registry-service` | Provider | Resolusi device context dan pengelolaan status administratif locker/device. |
| `session-service` | Provider | Context sesi, create/complete/force-close session, tap history, operational state. |
| `billing-service` | Provider | Tarif aktif dan perhitungan billing. |
| `card-service` | Provider | Verifikasi kartu/minimum balance/debounce dan atomic charge. |
| `analytics-service` | Consumer | Menerima data completed session untuk agregasi melalui INT-ANL-01. |
| `telemetry-service` | Integrasi IoT/telemetry | Menerima dan menyimpan telemetry listrik. Batas ownership MQTT transport untuk tap/hardware/command masih perlu difinalisasi. |
| `auth-service` | Identity provider | Autentikasi pengguna dashboard dan role OWNER/OPERATOR. |

## 3.3 Non-goals

- Menyimpan data master station, locker, device, atau certificate metadata.
- Menyimpan kartu, raw UID, UID hash sebagai data master, balance, atau wallet transaction.
- Mengelola tariff configuration atau menjadi sumber kebenaran perhitungan tarif.
- Memiliki charging session, tap event history, atau locker operational state.
- Menyimpan telemetry listrik/power curve.
- Menyimpan analytics aggregate.
- Mengelola autentikasi/password/JWT lifecycle.
- Menjalankan safety interlock relay pada backend; relay door-open cut-off harus lokal di ESP32.
- Menyediakan payment gateway, top-up, refund otomatis, atau saldo offline.

# 4. Responsibilities, Scope, dan Boundary

## 4.1 In Scope

1. Menerima/menangani event RFID tap yang diteruskan dari jalur MQTT yang disepakati.
2. Memvalidasi device context melalui `INT-REG-01`.
3. Meminta Session Service menentukan konteks dan hak tap melalui `INT-SES-01`.
4. Mengorkestrasi verifikasi kartu untuk Tap In melalui `INT-CRD-01`.
5. Mengambil konfigurasi tarif aktif melalui `INT-BIL-01` pada proses yang sesuai.
6. Mengorkestrasi pembuatan sesi melalui `INT-SES-02`.
7. Mengorkestrasi billing calculation, card charge (`INT-CRD-02`), dan session completion (`INT-SES-03`) pada Tap Out.
8. Mengirim `START_SESSION`, `STOP_SESSION`, `ADMIN_UNLOCK`, `SET_OUT_OF_SERVICE`, atau `SET_ACTIVE` melalui MQTT-04 sesuai alur.
9. Mengirim layar/pesan/receipt melalui MQTT-05.
10. Mengirim data sesi selesai ke Analytics melalui `INT-ANL-01` sesuai kontrak.
11. Menyediakan `API-CORE-01` dan `API-CORE-02`.
12. Mengelola request correlation, idempotent orchestration, error mapping, log, metrics, traces, dan failure recovery.

## 4.2 Out of Scope

| Area | Owner | Batas Core |
|---|---|---|
| Station/locker/device master dan status administratif | Device Registry | Core memanggil Registry; tidak mengubah tabel `stations`, `lockers`, atau `devices` secara langsung. |
| Provisioning/replacement/revoke X.509 | Device Registry | Core hanya menolak event dari device yang tidak diizinkan berdasarkan context Registry. |
| Kartu, UID hash, saldo, status kartu | Card | Core mengirim identitas hash untuk verifikasi; tidak menyimpan/mengubah saldo. |
| Wallet transaction/payment debit | Card | Core hanya mengirim amount dan idempotency key; Card yang menjamin atomic debit dan ledger. |
| Tarif dan perhitungan finansial | Billing | Core meminta konfigurasi/hasil kalkulasi; tidak menduplikasi formula perhitungan. |
| Charging session, tap history, physical state | Session | Core memanggil API Session; tidak query/write tabel Session. |
| Electrical telemetry dan power curve | Telemetry | Core tidak menyimpan data listrik periodik. |
| Business analytics | Analytics | Core hanya mengirim completed-session fact; analytics aggregation bukan tugas Core. |
| Device safety | ESP32 firmware | Backend tidak boleh menjadi satu-satunya mekanisme relay cut-off. |

## 4.3 Data Ownership

<badge color="success">Tidak memiliki tabel bisnis</badge>

| Area | Ownership Core | Ketentuan |
|---|---|---|
| PostgreSQL database `cazka` | Tidak ada tabel saat ini | Tidak membuat tabel baru hanya untuk mencerminkan data domain lain. |
| `tap_events` | Tidak dimiliki | Session Service menyimpan event tap dan hasilnya. |
| `charging_sessions` | Tidak dimiliki | Session Service menyimpan status, timestamp, energy snapshot, dan billing breakdown. |
| `wallet_transactions` | Tidak dimiliki | Card Service menyimpan percobaan charge dan hasil debit. |
| `lockers`, `devices` | Tidak dimiliki | Device Registry Service pemilik data master. |
| `device_telemetries` | Tidak dimiliki | Telemetry Service pemilik data telemetry. |
| `tariff_configs` | Tidak dimiliki | Billing Service pemilik tarif. |
| Orchestration transient state | In-memory/transport state hanya jika diperlukan | Persistensi, durable inbox/outbox, atau workflow state table belum disetujui dan berstatus `PENDING`. |

Karena Core tidak memiliki tabel pada ERD v0.4, Core tidak boleh membuat direct repository/DAO untuk tabel domain service lain. Jika kelak diperlukan durable orchestration state atau outbox, usulan tabel, ownership, transaction boundary, dan perubahan ERD harus disetujui sebelum implementasi.

## 4.4 Repository Interaction

| Provider/Consumer | Contract | Arah | Fungsi | Status |
|---|---|---|---|---|
| Registry | `INT-REG-01` | Core → Registry | Resolve deviceId menjadi locker/station dan memeriksa izin transaksi. | Tersedia |
| Session | `INT-SES-01` | Core → Session | Menentukan TAP_IN/TAP_OUT serta ownership/context sesi. | Tersedia |
| Billing | `INT-BIL-01` | Core → Billing | Mengambil konfigurasi tarif aktif. | Tersedia, contoh payload lama perlu reconciliation |
| Card | `INT-CRD-01` | Core → Card | Verifikasi status, debounce, dan minimum balance saat Tap In. | Tersedia, request masih memakai nominal lama dan perlu integer Rupiah |
| Card | `INT-CRD-02` | Core → Card | Charge saldo secara atomik pada Tap Out. | Tersedia, payload amount perlu integer Rupiah |
| Session | `INT-SES-02` | Core → Session | Membuat charging session ACTIVE. | Tersedia, perlu selaras dengan idempotency/field final |
| Session | `INT-SES-03` | Core → Session | Menyelesaikan sesi dan menyimpan billing/time/energy detail. | Tersedia, field lama time/overtime/decimal perlu reconciliation |
| Analytics | `INT-ANL-01` | Core → Analytics | Mengirim completed-session fact untuk agregasi. | Tersedia, monetary field perlu integer Rupiah |
| Device | MQTT-04 / MQTT-05 | Core → device | Command dan display. | Topic tersedia; ownership transport publisher masih PENDING |
| Device | MQTT-01 / MQTT-02 | Device → backend | Tap event dan hardware-state update. | Topic tersedia; ownership transport subscriber/forwarder masih PENDING |
| Registry | Belum ada ID internal teridentifikasi | Core → Registry | Update administratif locker ACTIVE/OOS dari API-CORE-02. | `PENDING` kontrak internal dan writer ownership |
| Session | Belum ada ID internal teridentifikasi | Core → Session | Force-close sesi aktif ke `FORCE_CLOSED_ADMIN` dan fee waiver. | `PENDING` kontrak force-close |
| Billing | Belum ada ID internal teridentifikasi | Core → Billing | Perhitungan billing menggunakan session tariff snapshot dan energy/rental snapshot. | `PENDING` kontrak calculation |
| Audit | Belum ada ID internal teridentifikasi | Core → audit owner | Mencatat actor, reason, target, hasil manual override. | `PENDING` jalur penulisan audit |

# 5. Actors, Roles, dan Permissions

| Actor | Hak akses | Implementasi |
|---|---|---|
| OWNER | API-CORE-01 manual unlock; API-CORE-02 mengubah service status locker. | Diizinkan sesuai API Schema. |
| OPERATOR | API-CORE-01 manual unlock; API-CORE-02 mengubah service status locker. | Diizinkan sesuai API Schema. |
| Core internal service identity | Memanggil Registry, Session, Billing, Card, Analytics sesuai orchestration. | Harus memakai mekanisme autentikasi internal yang disetujui. Detail credential/client authentication `PENDING`. |
| ESP32/device | Mengirim event MQTT dan menerima command/display sesuai device identity/policy. | Authentikasi mTLS X.509 dan IoT policy per device; Core tidak boleh mempercayai deviceId dari payload saja tanpa validasi Registry. |

Authorization endpoint wajib ditegakkan backend. API Gateway boleh melakukan pemeriksaan token di edge, tetapi Core tetap harus memastikan role OWNER/OPERATOR tersedia dan sesuai untuk API-CORE-01/02. Cara meneruskan user identity dari Gateway ke Core harus mengikuti mekanisme internal yang disepakati; jangan mempercayai header user buatan client publik.

# 6. Architecture dan Dependencies

## 6.1 Architecture Style

Core menggunakan Lightweight Hexagonal Architecture, package-by-feature, dan pemisahan `api`, `application`, `domain`, serta `infrastructure`.

```text
ESP32 / Dashboard
       |
       | MQTT-01/02                 HTTP API-CORE-01/02
       v                                  v
Inbound Adapter                     REST Controller
       |                                  |
       +---------------+------------------+
                       v
                 Application Use Cases
                       |
           +-----------+------------+
           |           |            |
           v           v            v
      Tap Flow     Locker Ops    Display/Command
      Orchestrator Use Cases      Use Cases
           |
           v
       Domain Policies
           |
           v
      Outbound Ports
           |
  +--------+---------+---------+---------+----------+
  |        |         |         |         |          |
Registry Session  Billing    Card   Analytics   Device MQTT
 Client  Client   Client    Client   Client     Adapter (PENDING
                                                  transport owner)
```

Domain/application layer tidak bergantung pada Spring MVC, JPA, AWS SDK, MQTT library, atau WebClient implementation. Dependency diarahkan ke abstraction/port.

## 6.2 Service Interaction Principles

1. Gunakan kontrak internal provider, bukan direct table access.
2. Core bertanggung jawab pada urutan orkestrasi dan keputusan alur; provider bertanggung jawab atas domain state dan validasi final domain miliknya.
3. Setiap operasi yang dapat diulang wajib idempotent atau memiliki strategi deduplication.
4. Retry hanya transient error sesuai global convention, maksimal 3 percobaan awal dengan exponential backoff. Jangan retry business rejection.
5. Jangan menahan transaksi database provider saat menunggu network call lintas-service.
6. Core tidak mengklaim transaksi selesai hanya karena command berhasil dipublish ke broker.
7. Publish MQTT tidak sama dengan bukti relay, door lock, atau solenoid telah mencapai state yang diharapkan.

## 6.3 Dependencies

| Dependency | Penggunaan | Status |
|---|---|---|
| Java 25 | Bahasa backend | DISETUJUI |
| Spring Boot 4.1.1 | Framework | DISETUJUI |
| Maven | Build | DISETUJUI |
| Spring Web | API-CORE-01/02 | Standar backend |
| Spring Security | Authorization integration | Mengikuti baseline; internal identity propagation masih PENDING |
| HTTP client | Memanggil Registry/Session/Billing/Card/Analytics | Implementasi client final belum ditetapkan; gunakan adapter interface |
| MQTT client/AWS IoT SDK | Publish/consume MQTT-01/02/04/05 jika transport dimiliki Core | PENDING ownership transport dan detail credential |
| Spring Cloud Config Client | Mengambil YAML dan resolved secret properties | DISETUJUI |
| Logback + SLF4J | Structured JSON logging | DISETUJUI |
| Micrometer + OpenTelemetry | Metrics dan tracing | DISETUJUI |
| CloudWatch Logs/Metrics + AWS X-Ray | AWS observability | DISETUJUI |
| Spring Data JPA/Hibernate | Tidak diperlukan selama Core tidak memiliki persistence sendiri | NOT APPLICABLE untuk baseline saat ini; review jika durable outbox disetujui |
| PostgreSQL access | Tidak ada kebutuhan query tabel domain langsung | NOT APPLICABLE untuk baseline saat ini; satu database fisik tetap `cazka` |

# 7. Business Flow dan State Orchestration

## 7.1 Tap Event Intake dan Classification

1. ESP32 membaca RFID dan mengirim MQTT-01 pada topic `chargelocker/v1/up/{device_id}/tap`.
2. Core menerima event melalui jalur transport yang akan difinalisasi. Payload tap mengikuti MQTT Catalog; tidak menambah `tapType` baru.
3. Core memeriksa idempotency key untuk mencegah event yang sama diproses sebagai transaksi baru.
4. Core memanggil `INT-REG-01` untuk memvalidasi device dan memperoleh locker/station context.
5. Jika device tidak dikenal atau REVOKED, event tidak boleh memicu transaksi/command.
6. Core memanggil `INT-SES-01` dengan `cardUidHash` dan `lockerId` untuk menentukan `TAP_IN` atau `TAP_OUT`, memastikan ownership, dan memeriksa active session.
7. Core mengikuti `determinedAction` dan `canProceed` dari Session Service; tidak membuat klasifikasi alternatif yang bertentangan dengan context tersebut.
8. Penolakan dicatat oleh Session Service melalui alur tap history yang kontraknya perlu dipastikan; Core mengirim MQTT-05 `ERROR_MESSAGE` dengan pesan sesuai rejection code.

## 7.2 Tap In

1. Validasi device via `INT-REG-01`: device, station, dan locker harus diizinkan untuk transaksi.
2. Periksa operational context dan klasifikasi TAP_IN via `INT-SES-01`; locker harus AVAILABLE dan kartu tidak memiliki sesi ACTIVE lain.
3. Ambil tarif saat ini melalui `INT-BIL-01`. Kontrak response lama memakai time-block/kWh/overtime; harus diubah agar memuat base fee, energy rate Rp/Wh, rental rate Rp/minute, minimum balance, PLN cost/kWh, tariff ID dan effective information sesuai billing baseline.
4. Panggil `INT-CRD-01` dengan card UID hash dan minimum balance untuk status, debounce, dan saldo minimum. Penolakan menghasilkan TapResultCode sesuai kontrak.
5. Panggil `INT-SES-02` untuk membuat charging session `ACTIVE`, menyertakan cardId, cardUidHash, stationId, lockerId, deviceId, tariffId, idempotency key, dan field final yang disepakati provider.
6. Setelah session creation berhasil, kirim command MQTT-04 `START_SESSION` kepada device dan display MQTT-05 yang memandu pengguna memasukkan perangkat lalu menutup pintu.
7. ESP32 menjaga relay OFF saat pintu terbuka. Ketika pintu tertutup, ESP32 menjalankan safety flow lokal; rental mulai saat door close pertama dan initial energy baseline hanya diambil setelah relay benar-benar ON.
8. Core tidak menganggap `currentEnergyWh` dari MQTT-01 saat Tap In sebagai baseline billing.
9. Tap In tidak memotong saldo; base fee hanya dicatat untuk pembayaran saat Tap Out.

**Failure boundary yang belum memiliki kontrak final:** jika session ACTIVE sudah dibuat tetapi publish START_SESSION gagal, API/internal operation tidak boleh dianggap berhasil oleh device. Strategi compensation/retry dan state recovery antara Core dan Session Service harus difinalisasi. Core tidak boleh menghapus atau mengubah session table secara langsung.

## 7.3 Tap Out

1. Core menerima tap dan memanggil `INT-REG-01`, lalu `INT-SES-01`.
2. Session context harus mengembalikan `TAP_OUT` dan memastikan card UID adalah pemilik sesi aktif di locker tersebut. Jika bukan pemilik, tolak `REJECTED_NOT_OWNER`.
3. Core memperoleh active session context termasuk `sessionId`, `tariffId`/tariff snapshot reference, `rentalStartedAt`, initial meter, dan data waktu lain yang dibutuhkan. Field response final dari `INT-SES-01` harus diselaraskan.
4. Ambil final accumulated meter reading pada Tap Out sesuai MQTT/device contract. Baseline saat Tap In bukan nilai initial meter; initial meter tetap berasal dari event saat relay benar-benar ON.
5. Validasi energy snapshot: baseline ada, final reading valid, final tidak lebih kecil dari initial, dan nilai dapat di-trace. Jika tidak valid, jangan menghitung/memotong energy charge berdasarkan nilai tebakan; tahan proses dan minta pemeriksaan manual.
6. Billing Service menghitung base fee, rental cost, energy cost, dan total cost berdasarkan tariff snapshot sesi dan meter/time snapshots. Kontrak internal calculation belum tersedia pada katalog; tetap PENDING sampai disepakati.
7. Jika hasil billing valid, Core memanggil `INT-CRD-02` dengan cardId, sessionId, amount integer Rupiah, dan idempotency key yang stabil.
8. Jika charge gagal karena saldo tidak cukup, saldo tidak berubah; sesi tetap ACTIVE; pintu tidak dibuka; tap result `REJECTED_LOW_BALANCE` dicatat dan display menampilkan kekurangan saldo. Tidak ada top-up CAZKA.
9. Jika charge SUCCESS, Core memanggil `INT-SES-03` untuk menyimpan rincian tagihan dan menyelesaikan session `COMPLETED`. Data yang dikirim harus memakai field final `baseCostRp`, `rentalCostRp`, `energyCostRp`, `totalCostRp`, `totalEnergyWh`, duration, end time, dan idempotency key sesuai kontrak yang direkonsiliasi.
10. Setelah completion sukses, Core menerbitkan MQTT-04 `STOP_SESSION` dan MQTT-05 `TAP_OUT_SUMMARY` dengan receipt: durasi, Wh, base/rental/energy/total cost dan remaining balance.
11. Core mengirim completed-session fact ke Analytics melalui `INT-ANL-01`; ingestion duplicate harus diabaikan oleh Analytics sesuai kontrak.

**Critical recovery:** jika Card Service sudah mengembalikan SUCCESS tetapi Session completion gagal/timeout, Core tidak boleh mengulang debit dengan key baru. Core harus mengulang/reconcile operasi dengan idempotency key charge yang sama dan memastikan satu hasil transaksi; mekanisme status-reconciliation antara Card, Session, dan Core belum lengkap di katalog dan berstatus `PENDING`.

## 7.4 Tap Out Insufficient Balance

- Card menolak charge sebagai insufficient balance dan tidak mengubah saldo.
- Session tetap ACTIVE.
- Locker tetap terkunci; charging dapat berlanjut bila pintu tertutup dan hardware interlock mengizinkan.
- Core mengirim rejection display yang sesuai.
- User harus memperoleh saldo melalui proses eksternal; CAZKA tidak menyediakan endpoint, UI, atau service top-up.

## 7.5 Tap In Door-close Timeout

- Timer timeout dimulai setelah Tap In berhasil, dengan default awal 60 detik dan konfigurasi yang dapat diubah melalui dashboard sesuai General PRD.
- Bila pintu tidak pernah ditutup sampai timeout, sesi menjadi `CANCELLED_TIMEOUT`, fee Rp0, tidak ada charge, dan kartu tidak lagi memiliki sesi ACTIVE.
- Loker tidak boleh kembali AVAILABLE sampai pintu tertutup dan kondisi lock aman tervalidasi.
- Session Service adalah pemilik perubahan status sesi. Core berkoordinasi dengan Session/ESP32 sesuai kontrak yang harus tersedia.
- Tidak ada command yang boleh menyebabkan pintu dipaksa terkunci ketika sensor menyatakan pintu masih terbuka.

## 7.6 Manual Unlock / Force Close — API-CORE-01

1. Dashboard mengirim `POST /api/v1/lockers/{lockerId}/manual-unlock` melalui API Gateway.
2. Core memastikan role OWNER/OPERATOR, locker ditemukan, alasan tersedia dan memenuhi validasi minimal 10 karakter sesuai API Schema, serta device aktif tersedia.
3. Core memeriksa current operational/session context. Jika sesi ACTIVE ada dan operasi memerlukan force close, Session Service harus menutup sesi dengan `FORCE_CLOSED_ADMIN` dan biaya dibebaskan. Tidak boleh ada charge payment.
4. Core mengirim MQTT-04 `ADMIN_UNLOCK`. Perangkat harus mematikan relay lokal dan membuka solenoid sesuai command semantics.
5. Core mengirim MQTT-05 `ERROR_MESSAGE`/informasi operasional yang sesuai bila diperlukan; command publish tidak dianggap bukti bahwa pintu fisik sudah terbuka.
6. Hardware state MQTT-02 menjadi sumber informasi fisik untuk mendeteksi door/lock/relay state setelah command.
7. Aksi, aktor, alasan, target locker, timestamp, dan hasil harus tercatat di audit log melalui writer yang ditetapkan.
8. Response API `MANUAL_UNLOCK_SENT` menyatakan command berhasil dikirim, bukan menyatakan pintu fisik terkonfirmasi sudah terbuka.

**PENDING:** kontrak force-close Session Service, validasi semantics `forceCompleteActiveSession=false` ketika sesi aktif, writer audit final, dan urutan transaksi/command agar session close serta physical unlock tetap konsisten.

## 7.7 Locker Service Status — API-CORE-02

1. Dashboard mengirim `PATCH /api/v1/lockers/{lockerId}/service-status` melalui API Gateway dengan status `OUT_OF_SERVICE` atau `ACTIVE` dan reason.
2. Core memvalidasi role OWNER/OPERATOR dan locker context.
3. Untuk perubahan ke `OUT_OF_SERVICE`, bila masih ada sesi aktif, API Schema menetapkan rejection `409 ERR_LOCKER_CURRENTLY_OCCUPIED`; sesi harus selesai atau manual unlock/force close lebih dahulu.
4. Core meneruskan perubahan administrative status ke Registry Service karena Registry adalah pemilik `lockers.status` dan `out_of_service_reason`.
5. Setelah status tersimpan, Core mengirim MQTT-04 `SET_OUT_OF_SERVICE` atau `SET_ACTIVE` dan MQTT-05 display status yang sesuai.
6. Physical state tetap dikonfirmasi melalui MQTT-02. `mqttCommandSent=true` menunjukkan publish result sesuai API sample, bukan konfirmasi actuator fisik.

**PENDING:** kontrak internal Registry untuk status update, urutan commit Registry dan publish MQTT, behavior API bila status tersimpan tetapi publish gagal, validasi reason, serta precondition untuk mengembalikan locker ke ACTIVE.

## 7.8 Payment Success tetapi Lock Gagal Membuka

- Jika charge SUCCESS dan Session sudah COMPLETED, pembayaran tidak dibatalkan.
- Relay harus OFF.
- Locker menjadi `OUT_OF_SERVICE` melalui Registry dan occupancy tetap `OCCUPIED` sampai perangkat dikeluarkan oleh petugas.
- Display meminta pengguna menghubungi Customer Service.
- Tidak ada debit kedua dan tidak ada refund otomatis.
- Core tidak boleh menyimpulkan lock gagal hanya karena command publish gagal/berhasil; gunakan hardware-state/sensor dan operational timeout rule yang disetujui. Batas waktu konfirmasi fisik masih PENDING.

# 8. Business Rules yang Diterapkan Core

| Rule ID | Aturan | Penerapan Core | Source/status |
|---|---|---|---|
| CORE-BR-01 | Core menginferensikan TAP_IN/TAP_OUT dari locker/session context; MQTT-01 tidak memerlukan tapType baru. | Selalu panggil Session context sebelum menentukan flow. | General BR-05; DISETUJUI |
| CORE-BR-02 | Tap In hanya bila device/station/locker aktif, kartu ACTIVE, minimum balance terpenuhi, tidak debounce, locker AVAILABLE, dan kartu tidak punya active session. | Orkestrasi Registry, Session, Billing, Card. | General BR-03; DISETUJUI |
| CORE-BR-03 | Tap Out hanya dari card owner pada active session locker. | Session context adalah sumber keputusan ownership. | General BR-04; DISETUJUI |
| CORE-BR-04 | Tidak ada charge pada Tap In. | Core hanya melakukan Card verify. | General BR-11/12; DISETUJUI |
| CORE-BR-05 | Tap Out insufficient balance mempertahankan ACTIVE session dan locked door. | Jangan kirim STOP_SESSION atau membuka pintu pada rejection. | General BR-13; DISETUJUI |
| CORE-BR-06 | Payment charge idempotent. | Gunakan idempotency key stabil sepanjang retry. | General BR-22; DISETUJUI |
| CORE-BR-07 | Session status, wallet ledger, tarif, dan device master dimiliki service terkait. | Tidak ada direct DB access. | General Section 6.2.1/13.1; DISETUJUI |
| CORE-BR-08 | Manual force close menghasilkan FORCE_CLOSED_ADMIN dan fee waiver. | Tidak boleh invoke Card charge; koordinasikan Session dan ADMIN_UNLOCK. | General BR-19; DISETUJUI |
| CORE-BR-09 | Publish MQTT bukan bukti actuator berhasil. | Verifikasi hardware-state MQTT-02. | MQTT convention; DISETUJUI |
| CORE-BR-10 | MQTT QoS 1 dapat menghasilkan duplicate delivery. | Tap event idempotent; state update tidak menggandakan operasi. | MQTT convention; DISETUJUI |
| CORE-BR-11 | Tidak ada FULL_BATTERY/NO_LOAD/OOS battery logic atau automatic relay cut dari telemetry threshold. | Abaikan/hapus branch lama. | General BR-23; DISETUJUI |
| CORE-BR-12 | Backend restart harus memulihkan orchestration berdasarkan domain service state. | Tidak menciptakan session/payment duplikat; relay safe state dikelola firmware. | General recovery; DISETUJUI |

# 9. Functional Requirements

| ID | Requirement | Acceptance criteria minimum | Status |
|---|---|---|---|
| FR-CORE-01 | Tap event intake | Event MQTT-01 tervalidasi, dikorelasikan, dan tidak diproses ganda. | DISETUJUI |
| FR-CORE-02 | Device context validation | Device REVOKED/unknown, station/locker inactive, atau locker OOS tidak memulai sesi. | DISETUJUI |
| FR-CORE-03 | Tap classification | Core mengikuti `determinedAction` dari INT-SES-01 dan tidak membuat tapType sendiri yang bertentangan. | DISETUJUI |
| FR-CORE-04 | Tap In orchestration | Card verify + active tariff + create session + START_SESSION/display dijalankan sesuai urutan. | DISETUJUI; failure compensation PENDING |
| FR-CORE-05 | Tap Out orchestration | Ownership check + valid final meter + billing calculation + atomic charge + session completion + STOP_SESSION/receipt. | DISETUJUI; billing calculation contract PENDING |
| FR-CORE-06 | Insufficient balance handling | Charge ditolak, saldo tidak berubah, session tetap ACTIVE, pintu tidak dibuka. | DISETUJUI |
| FR-CORE-07 | Duplicate tap protection | Pesan ulang dengan idempotency key sama tidak menciptakan session/charge kedua. | DISETUJUI |
| FR-CORE-08 | Manual unlock | API-CORE-01 memvalidasi role/reason/device dan mengorkestrasi fee-waived force close serta ADMIN_UNLOCK. | DISETUJUI; internal force-close/audit contract PENDING |
| FR-CORE-09 | Locker service status | API-CORE-02 meneruskan status ke Registry dan mengirim device command/display. | DISETUJUI; Registry operation/order failure behavior PENDING |
| FR-CORE-10 | Hardware state correlation | MQTT-02 digunakan untuk mengetahui door/lock/relay state, bukan asumsi dari publish command. | DISETUJUI |
| FR-CORE-11 | Analytics ingestion | Completed session dikirim ke INT-ANL-01; duplicate ignored oleh consumer. | DISETUJUI |
| FR-CORE-12 | Restart/reconnect recovery | Retry/recovery tidak menggandakan charge atau session; command physical state tidak diasumsikan berhasil. | DISETUJUI; durable orchestration state PENDING |
| FR-CORE-13 | Customer feedback | MQTT-05 digunakan untuk processing result, rejection, status, dan receipt sesuai screen enum. | DISETUJUI |

# 10. Public API Contract

Semua public API masuk melalui API Gateway. Response envelope tetap mengikuti API Schema General CAZKA:

- Success: `success`, `code`, `message`, `data`, `timestamp`.
- Error: `success`, `code`, `message`, `errors`, `timestamp`.
- `X-Request-Id` digunakan untuk correlation dan dikembalikan sebagai response header; tidak ditambahkan ke JSON body.

## 10.1 API-CORE-01 — Manual Unlock

| Atribut | Nilai |
|---|---|
| API ID | `API-CORE-01` |
| Visibility | Public API melalui Gateway |
| Method | `POST` |
| Path | `/api/v1/lockers/{lockerId}/manual-unlock` |
| Owner | Core Service |
| Access | `OWNER`, `OPERATOR` |
| Requirement | `FR-DSH-09` |
| Tujuan | Admin override: membuka paksa kunci locker melalui MQTT-04. |

Request body sesuai schema saat ini:

```json
{
  "reason": "Pengguna kehilangan kartu, identitas HP telah diverifikasi petugas.",
  "forceCompleteActiveSession": true
}
```

Success response sesuai schema:

```json
{
  "success": true,
  "code": "MANUAL_UNLOCK_SENT",
  "message": "Perintah buka kunci manual berhasil dikirim ke loker.",
  "data": {
    "commandId": "cmd-998877",
    "lockerId": "loc-001",
    "deviceId": "550e8400-e29b-41d4-a716-446655440000",
    "action": "ADMIN_UNLOCK",
    "sentAt": "2026-10-18T10:12:00Z"
  },
  "timestamp": "2026-10-18T10:12:00Z"
}
```

Error yang tersedia pada API Schema:

| HTTP | Error code | Kondisi |
|---:|---|---|
| 400 | `ERR_REASON_REQUIRED` | Reason tidak diisi atau kurang dari 10 karakter. |
| 422 | `ERR_NO_ACTIVE_DEVICE` | Locker tidak memiliki ESP32 berstatus ACTIVE. |
| 503 | `ERR_MQTT_PUBLISH_FAILED` | Publish command ke broker gagal. |

Aturan implementasi:
- Jangan menyimpan atau menampilkan raw credential device.
- Reason wajib dicatat pada audit trail melalui writer yang belum difinalisasi.
- `forceCompleteActiveSession=true` harus menyebabkan active session (jika ada) diakhiri sebagai `FORCE_CLOSED_ADMIN` dengan biaya dibebaskan; tidak boleh ada charge payment.
- Response `MANUAL_UNLOCK_SENT` menunjukkan command terkirim ke broker, bukan bukti sensor telah mengonfirmasi pintu terbuka.
- Validasi nilai `forceCompleteActiveSession=false` ketika terdapat active session masih PENDING.
- Jangan menambah HTTP error code/payload baru tanpa reconciliation API Schema.

## 10.2 API-CORE-02 — Locker Service Status

| Atribut | Nilai |
|---|---|
| API ID | `API-CORE-02` |
| Visibility | Public API melalui Gateway |
| Method | `PATCH` |
| Path | `/api/v1/lockers/{lockerId}/service-status` |
| Owner | Core Service sebagai orchestration endpoint; Registry sebagai data owner |
| Access | `OWNER`, `OPERATOR` |
| Requirement | Proses Bisnis #7, `FR-DSH-09` |
| Tujuan | Mengubah status locker menjadi `OUT_OF_SERVICE` atau `ACTIVE` dan memperbarui layar device. |

Request body sesuai schema saat ini:

```json
{
  "status": "OUT_OF_SERVICE",
  "reason": "Kabel colokan dalam loker sedang diperbaiki teknisi."
}
```

Success response sesuai schema:

```json
{
  "success": true,
  "code": "LOCKER_STATUS_CHANGED",
  "message": "Status operasional loker berhasil diperbarui.",
  "data": {
    "lockerId": "loc-001",
    "status": "OUT_OF_SERVICE",
    "reason": "Kabel colokan dalam loker sedang diperbaiki teknisi.",
    "mqttCommandSent": true,
    "updatedAt": "2026-10-18T10:15:00Z"
  },
  "timestamp": "2026-10-18T10:15:00Z"
}
```

Error yang tersedia pada API Schema:

| HTTP | Error code | Kondisi |
|---:|---|---|
| 409 | `ERR_LOCKER_CURRENTLY_OCCUPIED` | Locker masih memiliki sesi charging aktif. Selesaikan sesi atau lakukan manual unlock sebelum OOS. |

Aturan implementasi:
- Status valid yang ditampilkan pada Enum Catalog adalah `ACTIVE` dan `OUT_OF_SERVICE`.
- Registry tetap menjadi pemilik `lockers.status` dan `out_of_service_reason`; Core tidak melakukan SQL update langsung.
- Saat OOS, transaksi/tap baru harus ditolak sekalipun MQTT command gagal dikirim.
- `mqttCommandSent` tidak boleh ditafsirkan sebagai physical acknowledgement.
- Jalur internal Registry, status ACTIVE precondition, reason validation, dan response ketika persist berhasil tetapi MQTT publish gagal berstatus PENDING.

# 11. Internal API Contracts yang Dipakai

## 11.1 INT-REG-01 — Resolve Device Context

| Atribut | Nilai |
|---|---|
| Method/path | `GET /internal/v1/devices/{deviceId}/context` |
| Provider | Registry Service |
| Consumer | Core & Telemetry Service |
| Tujuan | Mengembalikan device, locker, station context dan izin transaksi. |

Field response utama: `deviceId`, `deviceStatus`, `lockerId`, `lockerLabel`, `lockerStatus`, `stationId`, `stationName`, `stationStatus`, `isAllowedToTransact`. Rejection code relevan: `REJECTED_DEVICE_REVOKED`, `REJECTED_LOCKER_OOS`, `ERR_UNKNOWN_DEVICE`.

## 11.2 INT-SES-01 — Check Session Context

| Atribut | Nilai |
|---|---|
| Method/path | `GET /internal/v1/sessions/check-context` |
| Provider | Session Service |
| Consumer | Core Service |
| Query | `cardUidHash`, `lockerId` |
| Tujuan | Menentukan apakah kartu sedang memiliki active session atau berhak melakukan Tap Out. |

Response menggunakan `determinedAction`, `canProceed`, `rejectionCode`, `activeSession`. Nilai `determinedAction` relevan adalah `TAP_IN` atau `TAP_OUT`; rejection mencakup `REJECTED_HAS_ACTIVE_SESSION` dan `REJECTED_NOT_OWNER`.

## 11.3 INT-BIL-01 — Current Tariff

| Atribut | Nilai |
|---|---|
| Method/path | `GET /internal/v1/tariffs/current` |
| Provider | Billing Service |
| Consumer | Core Service |
| Tujuan | Mengambil konfigurasi tarif. |

Response example API lama masih memiliki `timeBlockMinutes`, `feePerTimeBlock`, `feePerKwh`, overtime, max duration, dan max daily fee. Field ini bertentangan dengan business baseline terbaru. API harus direkonsiliasi ke `baseFeeRp`, `energyRateRpPerWh`, `rentalRateRpPerMinute`, `minBalanceRequiredRp`, `plnCostRpPerKwh`, `tariffId` dan effective date yang konsisten dengan Billing/ERD. Core tidak boleh mengimplementasikan field lama sebagai model billing aktif.

## 11.4 INT-CRD-01 — Verify Card for Tap In

| Atribut | Nilai |
|---|---|
| Method/path | `POST /internal/v1/cards/verify-for-tapin` |
| Provider | Card Service |
| Consumer | Core Service |
| Request lama | `cardUidHash`, `minBalanceRequired` |
| Tujuan | Validasi status kartu, debounce, dan kecukupan saldo minimum. |

Response menggunakan `isValid`, `cardId`, `currentBalance`, `rejectionCode`; rejection relevan `REJECTED_UNREGISTERED_CARD`, `REJECTED_LOW_BALANCE`, `REJECTED_DEBOUNCE_TAP`. Nilai uang harus direkonsiliasi menjadi integer Rupiah. Durasi debounce contoh 3 detik belum dipastikan sebagai konfigurasi final.

## 11.5 INT-CRD-02 — Atomic Card Charge

| Atribut | Nilai |
|---|---|
| Method/path | `POST /internal/v1/cards/charge` |
| Provider | Card Service |
| Consumer | Core Service |
| Request lama | `cardId`, `sessionId`, `amount`, `idempotencyKey` |
| Tujuan | Memotong saldo secara atomik dan mencatat wallet transaction. |

Response memakai `paymentSuccess`, `transactionId`, `balanceBefore`, `balanceAfter`, `failureCode`; replay dapat mengembalikan hasil sebelumnya melalui `isIdempotentReplay`. Amount dan saldo harus integer Rupiah. Charge menggunakan key yang sama pada retry.

## 11.6 INT-SES-02 — Create Active Session

| Atribut | Nilai |
|---|---|
| Method/path | `POST /internal/v1/sessions/start` |
| Provider | Session Service |
| Consumer | Core Service |
| Tujuan | Membuat session ACTIVE dan mengubah locker operational state menjadi OCCUPIED. |

Request yang tersedia memuat `cardId`, `cardUidHash`, `stationId`, `lockerId`, `deviceId`, `tariffId`, `idempotencyKey`. Response memuat `sessionId`, `status`, `startTime`. Field final dan duplikasi/replay response harus divalidasi dengan Session PRD.

## 11.7 INT-SES-03 — Complete Session

| Atribut | Nilai |
|---|---|
| Method/path | `POST /internal/v1/sessions/{sessionId}/complete` |
| Provider | Session Service |
| Consumer | Core Service |
| Tujuan | Menutup sesi, menyimpan billing breakdown, dan mengembalikan occupancy ke AVAILABLE. |

Request example lama memakai `timeCost`, `overtimeCost`, nominal decimal, serta energy decimal. Request wajib direkonsiliasi ke billing fields baru: `baseCostRp`, `rentalCostRp`, `energyCostRp`, `totalCostRp`, energi tervalidasi, waktu, estimasi PLN sesuai keputusan. Error yang tersedia adalah `ERR_SESSION_ALREADY_COMPLETED`. Idempotency dan behavior jika Card debit sudah SUCCESS tetapi completion gagal harus ditentukan bersama Session/Card.

## 11.8 INT-ANL-01 — Ingest Completed Session

| Atribut | Nilai |
|---|---|
| Method/path | `POST /internal/v1/analytics/ingest-completed-session` |
| Provider | Analytics Service |
| Consumer | Core Service |
| Tujuan | Mengirim data sesi selesai ke Analytics untuk agregasi. |

Request lama memuat sessionId, stationId, lockerId, cardId, durationSeconds, totalEnergyWh, totalCostRp, estimatedPlnCostRp, completedAt. Semua money fields harus integer Rupiah. Analytics mengembalikan acknowledged dan duplicate ignored result sesuai kontrak.

# 12. MQTT Contract

MQTT Catalog adalah sumber kebenaran topic, direction, QoS, retained, dan payload. Core tidak boleh membuat topic/payload baru tanpa perubahan katalog yang disetujui.

| MQTT ID | Topic | Arah | QoS / Retained | Peran Core |
|---|---|---|---|---|
| MQTT-01 | `chargelocker/v1/up/{device_id}/tap` | ESP32 → Backend | QoS 1 / No | Menerima/menangani event tap untuk orkestrasi. |
| MQTT-02 | `chargelocker/v1/up/{device_id}/hardware-state` | ESP32 → Backend | QoS 1 / Yes | Memakai hardware state/trigger untuk korelasi status fisik dan recovery. |
| MQTT-03 | `chargelocker/v1/up/{device_id}/telemetry` | ESP32 → Backend | QoS 0 / No | Bukan sumber periodic measurement milik Core; Telemetry Service menyimpan power data. |
| MQTT-04 | `chargelocker/v1/down/{device_id}/command` | Backend → ESP32 | QoS 1 / No | Mengorkestrasi publish command. |
| MQTT-05 | `chargelocker/v1/down/{device_id}/display` | Backend → ESP32 | QoS 1 / Yes | Mengorkestrasi display/pesan/receipt. |

## 12.1 Event dan Command Semantics

| Enum | Nilai yang relevan | Penggunaan |
|---|---|---|
| `TapType` | `TAP_IN`, `TAP_OUT` | Ditentukan Core berdasarkan Session context; bukan field wajib baru pada MQTT-01. |
| `TapResultCode` | `SUCCESS`, `REJECTED_UNREGISTERED_CARD`, `REJECTED_CARD_BLOCKED`, `REJECTED_LOW_BALANCE`, `REJECTED_DEBOUNCE_TAP`, `REJECTED_HAS_ACTIVE_SESSION`, `REJECTED_NOT_OWNER`, `REJECTED_LOCKER_OCCUPIED`, `REJECTED_LOCKER_OOS`, `REJECTED_DEVICE_REVOKED` | Hasil alur tap/rejection yang digunakan Session, Core, ESP32/display. |
| `HardwareTriggerEvent` | `INITIAL_BOOT`, `DOOR_OPENED`, `DOOR_CLOSED`, `LOCK_CHANGED`, `RELAY_CHANGED` | Memahami perubahan fisik dan pemulihan device. |
| `CommandAction` | `START_SESSION`, `STOP_SESSION`, `ADMIN_UNLOCK`, `SET_OUT_OF_SERVICE`, `SET_ACTIVE` | Command yang dipublish ke MQTT-04. |
| `DisplayScreenType` | `IDLE_AVAILABLE`, `CHARGING_IN_PROGRESS`, `TAP_OUT_SUMMARY`, `ERROR_MESSAGE`, `OUT_OF_SERVICE` | Screen type MQTT-05. |

## 12.2 MQTT Safety dan Reliability Rules

1. MQTT-01 dan MQTT-02 adalah uplink ESP32 → backend; MQTT-04 dan MQTT-05 adalah downlink backend → ESP32.
2. QoS 1 dapat mengirim duplicate delivery. Tap flow harus idempotent menggunakan idempotency key dari event sesuai payload catalog.
3. MQTT-02 retained state dapat menjadi snapshot state terakhir; tetap validasi freshness dan jangan memperlakukan stale retained state sebagai perubahan baru.
4. Tidak ada application-level command ACK khusus pada prototype. MQTT protocol acknowledgment bukan konfirmasi command telah dijalankan actuator.
5. Publish success hanya berarti broker menerima publish, bukan door lock/solenoid/relay berhasil.
6. Door OPEN → relay OFF harus dijalankan lokal oleh ESP32 tanpa menunggu Core/backend.
7. MQTT disconnect ketika sesi aktif tidak boleh menghilangkan local safety. Tidak ada Tap Out/transaksi sukses offline.
8. Saat ESP32 reboot, relay OFF; resume charging hanya setelah sinkronisasi session/device/door valid.
9. `currentEnergyWh` pada Tap In tidak digunakan sebagai baseline billing. Baseline hanya setelah relay benar-benar ON; final meter pada Tap Out.
10. MQTT-03 periodic telemetry adalah monitoring/power curve, bukan jumlah konsumsi billing.
11. Tidak ada status FULL_BATTERY/NO_LOAD, threshold payload, atau threshold command branch.

## 12.3 MQTT Transport Ownership — PENDING

General PRD menetapkan Core sebagai pihak yang mengorkestrasi penerbitan command/display, sementara Telemetry Service bertanggung jawab atas penerimaan/penyimpanan telemetry. Beberapa rancangan lama menyebut Telemetry Service sebagai pemilik koneksi MQTT backend. Batas teknis berikut belum dikunci:

- Apakah Core menjadi MQTT client langsung untuk subscribe MQTT-01/02 dan publish MQTT-04/05, atau Telemetry Service menjadi broker adapter/bridge yang meneruskan event ke Core dan menerima publish instruction dari Core.
- Jika ada bridge internal, kontrak API/event, authentication, timeout, retry, deduplication, dan error mapping-nya belum tersedia.
- Private certificate/key backend IoT hanya boleh diterima melalui Spring Cloud Config oleh service yang memang menjadi MQTT client. Jangan mengirim IoT private key ke service yang tidak membutuhkannya.

PRD ini menetapkan tanggung jawab bisnis Core terhadap event/command, bukan memutuskan ownership koneksi MQTT sebelum integrasi antar-repository disetujui.

# 13. Data Model dan Persistence

## 13.1 Logical Ownership

`core-service` tidak memiliki tabel pada ERD v0.4. Semua tabel berada dalam satu PostgreSQL database `cazka`, tetapi logical ownership masing-masing tetap berada pada service domain:

| Table | Owner | Cara Core mengakses |
|---|---|---|
| `stations`, `lockers`, `devices`, `registry_audit_logs` | Device Registry | Melalui Registry API. |
| `cards`, `wallet_transactions` | Card | Melalui Card API. |
| `tariff_configs` | Billing | Melalui Billing API. |
| `locker_operational_states`, `charging_sessions`, `tap_events` | Session | Melalui Session API. |
| `device_telemetries` | Telemetry | Melalui telemetry contract/API jika dibutuhkan; bukan direct SQL. |
| Analytics summary tables | Analytics | Melalui Analytics API. |
| `users`, `auth_audit_logs` | Auth | Melalui identity/audit contract yang disepakati. |

## 13.2 Database Configuration

- Database fisik CAZKA tetap satu PostgreSQL 18 database `cazka`.
- Core tidak membutuhkan akses SQL pada desain saat ini karena tidak memiliki tabel.
- Core tidak boleh menerima database credential lalu melakukan query ke tabel service lain.
- Jika durable inbox/outbox/workflow persistence dibutuhkan, buat proposal eksplisit untuk ownership tabel, ERD, manual SQL migration, GRANT, dan recovery; seluruhnya PENDING.
- Hibernate/JPA `ddl-auto: validate` dan manual migration tetap baseline global jika Core kelak memiliki persistence.

# 14. Engineering Implementation Convention — Core Specific

## 14.1 Folder Structure

```text
core-service/
├── src/
│   ├── main/
│   │   ├── java/com/cazka/core/
│   │   │   ├── CoreServiceApplication.java
│   │   │   ├── config/
│   │   │   │   ├── CoreProperties.java
│   │   │   │   ├── HttpClientConfiguration.java
│   │   │   │   ├── SecurityConfiguration.java
│   │   │   │   └── MessagingConfiguration.java          # hanya sesuai transport final
│   │   │   ├── common/
│   │   │   │   ├── correlation/
│   │   │   │   ├── error/
│   │   │   │   ├── logging/
│   │   │   │   └── validation/
│   │   │   ├── tap/
│   │   │   │   ├── api/
│   │   │   │   ├── application/
│   │   │   │   ├── domain/
│   │   │   │   └── infrastructure/
│   │   │   ├── manualoverride/
│   │   │   │   ├── api/
│   │   │   │   ├── application/
│   │   │   │   ├── domain/
│   │   │   │   └── infrastructure/
│   │   │   ├── lockeroperation/
│   │   │   │   ├── api/
│   │   │   │   ├── application/
│   │   │   │   ├── domain/
│   │   │   │   └── infrastructure/
│   │   │   ├── display/
│   │   │   │   ├── application/
│   │   │   │   ├── domain/
│   │   │   │   └── infrastructure/
│   │   │   └── integration/
│   │   │       ├── registry/
│   │   │       ├── session/
│   │   │       ├── billing/
│   │   │       ├── card/
│   │   │       ├── analytics/
│   │   │       └── device/
│   │   └── resources/
│   │       ├── application.yml
│   │       └── logback-spring.xml
│   └── test/
│       └── java/com/cazka/core/
│           ├── tap/
│           ├── manualoverride/
│           ├── lockeroperation/
│           ├── display/
│           └── integration/
├── pom.xml
├── mvnw
├── mvnw.cmd
└── README.md
```

Folder transport-specific seperti MQTT listener/publisher hanya dibuat setelah ownership koneksi disetujui. Jangan menambahkan dependency AWS IoT client pada Core jika Core bukan pemilik koneksi tersebut.

## 14.2 Layer Responsibilities

| Layer | Tanggung jawab | Larangan |
|---|---|---|
| `api` | REST controller, request/response DTO, validation, HTTP mapping. | Tidak menjalankan urutan multi-service langsung di controller. |
| `application` | Use case orchestration, port coordination, saga/retry flow, result mapping. | Tidak memuat JPA/HTTP/MQTT implementation. |
| `domain` | Tap action policy, workflow decision, validation policy, command/display intent. | Tidak bergantung pada Spring, API client, MQTT, atau entity persistence. |
| `infrastructure` | Implementasi HTTP/MQTT adapter, serialization, config, observability. | Tidak memuat business rules atau direct SQL ke tabel service lain. |
| `integration` | Client adapter per service/provider dan mapping kontrak. | Tidak boleh melewati public/internal contract dan melakukan direct DB access. |

## 14.3 Class/Module Responsibilities

| Class/module | Tanggung jawab | Boleh bergantung pada | Tidak boleh dilakukan |
|---|---|---|---|
| `ManualUnlockController` | Menerima API-CORE-01 dan response envelope. | ManualUnlockUseCase, DTO mapper. | Publish MQTT atau memanggil provider secara manual. |
| `LockerServiceStatusController` | Menerima API-CORE-02. | LockerServiceStatusUseCase. | Update Registry table langsung. |
| `TapEventHandler` | Menerima tap message dari inbound adapter dan menyerahkan ke use case. | ProcessTapEventUseCase. | Menyimpan business state di listener. |
| `ProcessTapEventUseCase` | Menjalankan idempotent tap orchestration. | Domain policy, provider ports, command/display ports. | Query tabel provider. |
| `DetermineTapActionPolicy` | Memastikan alur mengikuti action dari Session context. | Domain model. | Mengabaikan hasil `INT-SES-01`. |
| `TapInUseCase` | Orkestrasi Registry, Session, Billing, Card verify, session start, command/display. | Ports/provider abstractions. | Mengurangi saldo atau create session lewat SQL. |
| `TapOutUseCase` | Orkestrasi ownership, final meter validation, billing, charge, session complete, command/display, analytics. | Provider abstractions. | Menghitung ulang formula finansial di luar Billing domain. |
| `ManualUnlockUseCase` | Validasi role/context/reason, koordinasi force-close dan ADMIN_UNLOCK. | Registry/Session/device/audit ports. | Menganggap publish sebagai physical confirmation. |
| `LockerServiceStatusUseCase` | Orkestrasi status Registry dan device command/display. | Registry/device ports. | Update `lockers.status` langsung. |
| `RegistryClientAdapter` | Implementasi INT-REG-01 dan operasi Registry tambahan setelah kontrak tersedia. | HTTP client/config. | Membaca tabel Registry. |
| `SessionClientAdapter` | Implementasi INT-SES-01/02/03 dan future force-close contract. | HTTP client/config. | Menulis `charging_sessions`, `tap_events`, atau locker state melalui SQL. |
| `BillingClientAdapter` | Membaca tariff dan memakai calculation contract setelah tersedia. | HTTP client/config. | Menjadi pemilik tarif atau menduplikasi pricing formulas. |
| `CardClientAdapter` | Verify/charge melalui INT-CRD-01/02. | HTTP client/config. | Menyimpan balance atau wallet ledger lokal. |
| `AnalyticsClientAdapter` | Mengirim completed-session fact melalui INT-ANL-01. | HTTP client/config. | Menghitung agregasi dashboard. |
| `DeviceCommandPort` | Abstraksi publish command MQTT-04. | Implementasi transport final. | Menyatakan command sudah dijalankan hardware. |
| `DisplayPort` | Abstraksi publish display MQTT-05. | Implementasi transport final. | Menambahkan screen enum/payload tanpa catalog update. |
| `TapResultMapper` | Memetakan domain/provider rejection ke TapResultCode dan display message. | Domain error catalog. | Mengubah rejection code resmi tanpa reconciliation. |

## 14.4 Design Patterns

| Pattern | Penggunaan Core | Batas penggunaan |
|---|---|---|
| Hexagonal Architecture / Ports & Adapters | Memisahkan use case dari API/HTTP/MQTT implementation. | Wajib pada batas eksternal; jangan membuat abstraction untuk setiap utility kecil. |
| Application Service / Use Case | `TapInUseCase`, `TapOutUseCase`, `ManualUnlockUseCase`, `LockerServiceStatusUseCase`. | Controller tetap tipis. |
| Adapter | Client Registry/Session/Billing/Card/Analytics dan device messaging. | Satu adapter per external boundary/contract. |
| Strategy | Hanya bila ada variasi nyata dalam alur/routing yang disetujui. | Jangan membuat strategy untuk dua enum TAP_IN/TAP_OUT bila if/switch sederhana memadai. |
| Mapper | Request/response provider DTO dan domain result. | Jangan membocorkan provider DTO ke API public. |
| Saga/process orchestration | Koordinasi multi-service Tap In/Tap Out dengan failure/retry handling. | Durable saga state/outbox table belum disetujui; baseline boleh orchestration synchronous, dengan recovery gap tetap dicatat. |
| Idempotent consumer | Menghindari pemrosesan ulang MQTT QoS 1. | Gunakan key dari kontrak; jangan mengarang payload key baru. |

## 14.5 DTO, Domain Model, dan Mapper

- Semua Java request/response DTO harus class biasa, bukan `record`.
- Pisahkan `ManualUnlockRequest`, `LockerServiceStatusRequest`, `ApiCoreResponse` DTO dari domain command.
- Internal provider DTO dipisah per provider/contract; jangan gunakan DTO Billing sebagai response API Core.
- MQTT payload DTO harus mengikuti MQTT Catalog dan tidak menambah field tanpa approval.
- Validasi reason manual unlock sesuai minimal 10 karakter yang tercantum pada API Schema.
- Jangan memasukkan raw card UID ke domain/log; Core menggunakan `cardUidHash` dari payload sesuai kontrak.
- Jangan serialisasi provider exception/stack trace ke HTTP response.

## 14.6 Data Access dan Transaction Boundary

Core tidak memiliki transactional database boundary pada business tables. Transaction boundary berada pada service owner:

- Card Service: atomic card charge dan wallet ledger.
- Session Service: create/complete/force-close session dan operational state.
- Registry Service: update status locker dan registry audit.
- Billing Service: tarif dan perhitungan.
- Analytics Service: aggregate update.

Core melakukan orchestration lintas-service, bukan transaksi ACID lintas service. Payment SUCCESS diikuti session completion gagal adalah critical partial-failure case; pemulihan harus menggunakan idempotency key sama dan reconciliation provider, bukan debit baru.

## 14.7 External Client Policy

- Semua HTTP client memiliki connect timeout dan response/read timeout dari YAML/Config Server.
- Retry maksimal 3 percobaan awal hanya untuk transient failure sesuai global convention.
- Jangan retry 4xx/business rejection.
- Retry mutation memakai `idempotencyKey` yang sama.
- Propagasikan `X-Request-Id` pada service-to-service request.
- Propagasikan trace context OpenTelemetry.
- Internal API authentication/client identity harus mengikuti keputusan security global; detailnya PENDING.
- Circuit breaker/resilience4j tidak diwajibkan untuk prototype kecuali disetujui; jangan menambah dependency tanpa kebutuhan jelas.

# 15. Error Handling, Resilience, dan Recovery

## 15.1 Error Category

| Kategori | Contoh | Handling Core |
|---|---|---|
| Validation | Reason kosong/terlalu pendek; malformed hash event | Tolak request/event; jangan panggil downstream mutasi. |
| Business rejection | Card blocked, low balance, active session, not owner, locker OOS | Catat hasil melalui owner tap log path, tampilkan rejection message; jangan retry. |
| Provider not found | Unknown device/card/session | Map ke error/rejection sesuai provider contract. |
| Transient provider failure | HTTP timeout, connection reset, 5xx | Retry bounded sesuai idempotency/side-effect policy. |
| MQTT publish failure | Broker unavailable | Jangan mengklaim device command berhasil; jalankan recovery/compensation yang telah disepakati. |
| Partial transaction | Charge SUCCESS, session completion failure | Reconcile dengan key yang sama; jangan debit kedua. |
| Physical actuator failure | Door/lock tidak berubah setelah command | Gunakan MQTT-02/sensor state; mark/refer OOS sesuai operational flow. |
| Unknown/inconsistent state | Backend session dan hardware state tidak cocok | Fail safe, block new tap, reconcile, staff handling bila tidak dapat dipulihkan. |

## 15.2 Tap In Failure Matrix

| Kondisi | Core action | Business result |
|---|---|---|
| Unknown/revoked device | Reject sebelum provider mutation. | Tidak membuat session. |
| Locker/station OOS/inactive | Reject transaction. | Tidak membuat session. |
| Card unregistered/blocked | Tampilkan rejection. | Tidak membuat session. |
| Card has active session elsewhere | Reject sesuai Session context. | Tidak membuat session baru. |
| Minimum balance not met | Reject dari Card verify. | Tidak ada debit/session start. |
| No active tariff | Jangan create session; tampilkan service error. | Tap In gagal. |
| Session create conflict | Return/reconcile existing idempotent outcome. | Tidak ada duplicate active session. |
| START_SESSION publish failure | Do not report successful unlock; recovery/compensation policy required. | PENDING session-command failure handling. |

## 15.3 Tap Out Failure Matrix

| Kondisi | Core action | Business result |
|---|---|---|
| Wrong card owner | Reject `REJECTED_NOT_OWNER`. | Session tetap ACTIVE, locker tetap locked. |
| Card insufficient balance | Simpan/teruskan failed charge result. | Session ACTIVE, no debit, no unlock. |
| Initial/final meter invalid | Stop billing/charge flow. | Manual inspection; no guessed energy charge. |
| Billing calculation unavailable | Do not charge. | Session remains active; retry only transient failure. |
| Charge request timeout | Retry/reconcile with same idempotency key. | Never use a new key for same attempt. |
| Charge SUCCESS; Session completion fails | Reconcile with same payment transaction. | No second charge. |
| STOP_SESSION publish fails after completion | Session/payment remain completed/success; notify operational issue and reconcile command. | Do not rollback successful payment. |
| Lock fails to open | Use MQTT-02/sensor evidence and operational flow. | Session COMPLETED, wallet SUCCESS, relay OFF, locker OOS, occupancy remains OCCUPIED until handled. |

## 15.4 Offline and Restart

- MQTT disconnect does not authorize offline Tap Out completion or offline payment.
- Existing previously authorized session may continue charging only when door closed and ESP32 local interlock remains valid.
- ESP32 buffers telemetry with original timestamp and replays after reconnect; Core must avoid treating replayed telemetry as a new tap.
- ESP32 restart starts relay OFF. Core must not ask device to resume until Registry/Session/device/hardware state is reconciled.
- Backend restart recovers source-of-truth session/payment state from Session/Card providers. Core must not recreate a session/payment from a replayed event already processed.
- Durable Core inbox/outbox/workflow persistence is PENDING; no Core-owned table may be added without ERD approval.

# 16. Security dan Privacy Requirements

| ID | Requirement |
|---|---|
| SEC-CORE-01 | API-CORE-01/02 hanya menerima user terautentikasi dengan role OWNER/OPERATOR. |
| SEC-CORE-02 | User identity/role dari API Gateway harus diteruskan melalui trusted internal mechanism; jangan mempercayai client-supplied identity header. |
| SEC-CORE-03 | Device context harus divalidasi melalui Registry; payload deviceId saja tidak cukup untuk mengotorisasi transaksi. |
| SEC-CORE-04 | MQTT mTLS X.509 dan IoT policy mengikuti device/backend identity dan least privilege. |
| SEC-CORE-05 | Core hanya menerima IoT backend credential melalui Spring Cloud Config bila Core diputuskan sebagai MQTT client. Jika tidak, Core tidak menerima private key/certificate. |
| SEC-CORE-06 | Secret tidak boleh disimpan dalam source/YAML Git, image, request response, maupun log. |
| SEC-CORE-07 | Raw card UID tidak boleh ditulis di log. UID hash tetap diperlakukan sebagai identifier sensitif dan dimasking saat logging. |
| SEC-CORE-08 | Reason, actor, target locker, dan outcome manual override harus diaudit. Writer audit belum difinalisasi. |
| SEC-CORE-09 | Core tidak boleh bypass service boundaries dengan mengakses tabel service lain. |
| SEC-CORE-10 | Internal service calls harus menggunakan authentication/authorization mechanism yang disetujui; detailnya PENDING. |

# 17. Configuration dan Single Runtime Environment

Core mengikuti satu runtime environment resmi `development`. Local run bukan environment baru. Testing memakai disposable database/provider stubs/Testcontainers dan fixture yang terisolasi.

## 17.1 Spring Boot/YAML

```yaml
server:
  port: 8086

spring:
  application:
    name: core-service
  threads:
    virtual:
      enabled: true
```

Core tidak menambahkan `spring.datasource` pada konfigurasi final selama tidak memiliki tabel/persistence sendiri. Bila ada keputusan durable outbox/workflow, datasource properties akan mengikuti baseline global `CAZKA_POSTGRES_HOST`, `CAZKA_POSTGRES_PORT`, `CAZKA_POSTGRES_DATABASE`, `CAZKA_POSTGRES_USERNAME`, `CAZKA_POSTGRES_PASSWORD` yang di-resolve melalui Spring Cloud Config.

## 17.2 Configuration Properties

| Property/secret | Tujuan | Sumber | Status |
|---|---|---|---|
| `server.port` | Port HTTP Core | YAML/Config Server | DISETUJUI: `8086` |
| `spring.application.name` | App identity untuk Config Server | YAML/Config Server | DISETUJUI: `core-service` |
| `spring.threads.virtual.enabled` | Virtual threads | YAML/Config Server | DISETUJUI: `true` |
| Internal Registry URL | INT-REG-01 dan future Registry contract | YAML/Config Server | PENDING exact property name/value |
| Internal Session URL | INT-SES-01..03 dan future force close | YAML/Config Server | PENDING exact property name/value |
| Internal Billing URL | INT-BIL-01 dan calculation contract | YAML/Config Server | PENDING exact property name/value |
| Internal Card URL | INT-CRD-01/02 | YAML/Config Server | PENDING exact property name/value |
| Internal Analytics URL | INT-ANL-01 | YAML/Config Server | PENDING exact property name/value |
| HTTP connect/read timeout | Client timeout | YAML/Config Server | Value PENDING; must not hard-code |
| AWS IoT endpoint/region | Broker connection if Core owns MQTT | YAML/Config Server | Region `ap-southeast-1`, port `8883`; ownership PENDING |
| Backend IoT private certificate/key | mTLS credential if Core owns MQTT | AWS Secrets Manager via Config Server | Only if transport ownership assigned to Core |
| `CAZKA_POSTGRES_*` | Datasource if persistence later approved | AWS Secrets Manager via Config Server for username/password; YAML for host/port/database | Not required by current Core data ownership |

No `application.properties` file is used. Config Server is the single path for resolved application secrets; Core must not query AWS Secrets Manager directly.

# 18. Logging, Audit, dan Observability

## 18.1 Logging Standard

Implementation: Logback + SLF4J, structured JSON encoder, MDC. Required/global fields should follow General & Engineering PRD v1.1, including `timestamp`, `level`, `service`, `environment`, `logger`, `message`, `requestId`, `traceId` when available, `operation`, `durationMs` when relevant, and safe outcome/error context.

Core-specific safe context fields:

- `deviceId`, `lockerId`, `stationId`, `sessionId` where known.
- `tapType` after Core has determined action.
- `idempotencyKey` in masked/truncated form if needed; do not expose full sensitive correlator unnecessarily.
- Provider name/operation and status.
- MQTT ID/topic class, not certificate/private key or raw credential.
- `commandAction` / `displayScreenType`.
- `errorCode` / `rejectionCode`.

Do not log card UID raw. Hash is sensitive; log only a masked representation if operational troubleshooting requires it. Never log password, JWT, refresh token, certificate private key, AWS secret, or complete request/response bodies by default.

## 18.2 Core Operation Log Map

| Operation | Normal level | Rejection/failure level | Safe context |
|---|---|---|---|
| Tap event received | INFO | WARN for malformed/duplicate according to handling | requestId/message correlation, deviceId, lockerId if known, idempotency key masked |
| Registry context lookup | DEBUG/INFO | WARN for unknown/revoked/OOS; ERROR for provider outage | provider, deviceId, result/errorCode, durationMs |
| Session context classification | INFO | WARN for not owner/active session/occupied | sessionId if known, lockerId, action, rejectionCode |
| Card verification | INFO for result summary | WARN for blocked/low balance/debounce | cardId if known, masked card hash, rejectionCode; never raw UID |
| Billing call | INFO | ERROR on unavailable/invalid billing result | tariffId, sessionId, provider status; no secret |
| Card charge | INFO on final payment outcome | WARN insufficient balance; ERROR provider/system failure | sessionId, transactionId if returned, amountRp, idempotency masked, outcome |
| Session create/complete | INFO | WARN business conflict; ERROR unexpected provider failure | sessionId, lockerId, provider result |
| MQTT command/display publish | INFO | ERROR publish failure | mqttId, action/screen, deviceId, result; no private key |
| Manual unlock | INFO audit reference | WARN denied; ERROR failure | actorId, lockerId, reason reference/controlled text, command result |
| Locker service status change | INFO | WARN conflict; ERROR Registry/MQTT failure | actorId, lockerId, target status, reason, provider result |
| Analytics ingest | INFO | WARN duplicate ignored; ERROR provider outage | sessionId, acknowledgement/duplicate, duration |

## 18.3 Audit Separation

Application log bukan pengganti audit log. Manual override dan perubahan locker service status harus diaudit dengan actor, reason, target, timestamp, action, old/new status, dan outcome. Jalur writer audit (Registry audit, Auth audit, atau audit endpoint khusus) belum final dan ditandai PENDING. Core tidak boleh menulis tabel audit service lain secara langsung.

## 18.4 Metrics and Traces

Instrumentation: Micrometer + OpenTelemetry. Backend: Amazon CloudWatch Logs, CloudWatch Metrics, AWS X-Ray melalui CloudWatch Transaction Search, CloudWatch Agent sebagai collector.

Metrics yang relevan:
- Tap event received, processed, duplicate, accepted, rejected, by rejection code.
- Tap In/Tap Out orchestration success/failure and duration.
- Downstream request duration/error rate per provider.
- Charge flow success, insufficient balance, timeout, and reconciliation-needed count (tanpa sensitive card identifier).
- MQTT publish attempt/failure by command type if Core owns publisher.
- Manual unlock attempt/success/failure.
- Locker service status operation success/failure.
- Analytics ingest acknowledgement/duplicate/failure.

Trace spans harus memisahkan provider calls agar bottleneck lintas-service terdeteksi. Target latency, SLO, retention, alert threshold tetap PENDING bila belum ditetapkan General PRD.

# 19. Testing Strategy dan Test Matrix

## 19.1 Test Organization

```text
src/test/java/com/cazka/core/
├── tap/
│   ├── domain/
│   ├── application/
│   └── infrastructure/
├── manualoverride/
├── lockeroperation/
├── display/
└── integration/
```

Tools global: JUnit 5 + Mockito untuk unit test; Spring Boot Test + Testcontainers untuk integration test. API contract berdasarkan API Schema; MQTT contract berdasarkan MQTT Catalog. End-to-end cross-service tests dikoordinasikan melalui repository `integration-test`.

## 19.2 Mandatory Core Test Matrix

| Test ID | Type | Scenario | Expected result |
|---|---|---|---|
| CORE-T01 | Unit | MQTT-01 event maps to TAP_IN when Session context says TAP_IN | TapInUseCase invoked only once for key |
| CORE-T02 | Unit | MQTT-01 event maps to TAP_OUT when Session context says TAP_OUT | TapOutUseCase invoked only for owner |
| CORE-T03 | Contract | Unknown device | No card/session mutation and proper rejection |
| CORE-T04 | Contract | Device REVOKED | No transaction/command initiated |
| CORE-T05 | Contract | Locker OUT_OF_SERVICE | Tap rejected |
| CORE-T06 | Integration | Card below minimum balance | No session created and no command to start locker |
| CORE-T07 | Integration | Card already has active session elsewhere | Rejection `REJECTED_HAS_ACTIVE_SESSION` |
| CORE-T08 | Integration | Duplicate MQTT-01 with same idempotency key | Same logical outcome; no duplicate session/payment |
| CORE-T09 | Integration | INT-SES-02 returns session conflict | No second active session |
| CORE-T10 | Integration | No active tariff | Tap In does not start session |
| CORE-T11 | Integration | Final meter missing/invalid/final below initial | No charge; inspection/recovery path |
| CORE-T12 | Integration | Tap Out uses card other than owner | `REJECTED_NOT_OWNER`; session unchanged |
| CORE-T13 | Integration | Tap Out insufficient balance | No balance mutation, no session completion, no unlock |
| CORE-T14 | Integration | Card charge response timeout | Retry with same idempotency key; no duplicate debit |
| CORE-T15 | Integration | Charge SUCCESS followed by Session completion failure | Reconciliation required; no second charge |
| CORE-T16 | Integration | Successful Tap Out | Session COMPLETED, STOP_SESSION/display, Analytics ingest |
| CORE-T17 | Contract | API-CORE-01 empty/short reason | `400 ERR_REASON_REQUIRED` |
| CORE-T18 | Integration | API-CORE-01 no active device | `422 ERR_NO_ACTIVE_DEVICE` |
| CORE-T19 | Integration | API-CORE-01 MQTT publish failure | `503 ERR_MQTT_PUBLISH_FAILED`; no false physical-success claim |
| CORE-T20 | Integration | API-CORE-01 active session force close | Session `FORCE_CLOSED_ADMIN`, fee Rp0, no Card charge, ADMIN_UNLOCK command |
| CORE-T21 | Integration | API-CORE-02 locker occupied | `409 ERR_LOCKER_CURRENTLY_OCCUPIED` |
| CORE-T22 | Integration | API-CORE-02 OOS update, MQTT publish failure | Persisted/admin status and publish failure reconciled according to finalized policy; behavior currently PENDING |
| CORE-T23 | MQTT contract | Duplicate MQTT-02 state message | State update idempotent; no duplicate business action |
| CORE-T24 | Integration | Command publish succeeds but no physical state change | No claim of actuator success; hardware/operational failure detected via sensor/timeout policy |
| CORE-T25 | Recovery | Backend restart with active session | No duplicate create/charge; device relay safety remains local |
| CORE-T26 | Recovery | MQTT disconnect/reconnect during active session | No offline Tap Out success; replay does not duplicate tap/payment |
| CORE-T27 | Integration | Payment success but lock fails to open | Session/payment remain completed/success; locker OOS and occupancy occupied |
| CORE-T28 | Security | OPERATOR/OWNER role behavior on API-CORE-01/02 | Only authorized role can invoke; unauthorized request denied |
| CORE-T29 | Security | Forged actor header from public client | Core does not trust client-supplied identity |
| CORE-T30 | Observability | Downstream/provider failure | requestId/traceId and provider operation correlation available without sensitive fields |

## 19.3 Test Data and Environment

- Satu runtime environment: `development`.
- Unit/integration tests memakai isolated fixtures, provider stubs, Testcontainers/disposable DB bila dependency database dibutuhkan oleh provider tests.
- Core test sendiri tidak perlu database selama tidak memiliki persistence.
- Jangan memakai credential, card UID, JWT, certificate, atau secret development utama pada automated test yang membagikan log tanpa redaction.
- MQTT integration test boleh memakai AWS IoT development endpoint/credential khusus bila tersedia; local broker/testing adapter dapat dipakai hanya setelah disepakati dengan firmware/integration team.

# 20. Non-Functional Requirements

| ID | Kategori | Requirement | Status |
|---|---|---|---|
| NFR-CORE-01 | Reliability | Tap event dan mutasi lintas-service tidak menggandakan session atau charge pada retry/replay. | DISETUJUI |
| NFR-CORE-02 | Consistency | Core tidak mengklaim COMPLETED sebelum charge sukses dan Session completion berhasil. | DISETUJUI |
| NFR-CORE-03 | Fail-safe | Core tidak mengendalikan relay safety sebagai pengganti interlock lokal ESP32. | DISETUJUI |
| NFR-CORE-04 | Recovery | Partial failure charge/session diselesaikan melalui idempotent reconciliation, bukan debit ulang. | DISETUJUI; reconciliation contract PENDING |
| NFR-CORE-05 | Integration | Internal calls memiliki timeout, bounded retry transient, correlation, error mapping. | DISETUJUI |
| NFR-CORE-06 | Security | Owner/Operator authorization untuk manual override dan status change. | DISETUJUI |
| NFR-CORE-07 | Traceability | RequestId/traceId dan session/device/provider context tersedia pada logs/traces. | DISETUJUI |
| NFR-CORE-08 | Maintainability | Domain orchestration terpisah dari HTTP/MQTT adapters. | PROPOSAL DISETUJUI |
| NFR-CORE-09 | Performance | Numeric throughput/latency target belum tersedia. | PENDING |
| NFR-CORE-10 | Availability | Availability target/RTO/RPO belum tersedia. | PENDING |
| NFR-CORE-11 | Persistence | Durable Core inbox/outbox/workflow persistence belum ditetapkan. | PENDING |

# 21. Risks, Assumptions, dan Constraints

| ID | Risiko/asumsi/constraint | Dampak | Mitigasi/validasi | Status |
|---|---|---|---|---|
| R-CORE-01 | Tap event QoS 1 dapat duplicate | Session/charge duplicate | Idempotency pada event dan downstream mutation | DISETUJUI |
| R-CORE-02 | Charge SUCCESS namun Session complete gagal | User telah dibayar tetapi state session belum selesai | Same-key reconciliation dan provider status lookup | Kontrak recovery PENDING |
| R-CORE-03 | START_SESSION command gagal setelah Session ACTIVE | Session aktif tanpa pintu terbuka | Define compensation/retry policy dengan Session/firmware | PENDING |
| R-CORE-04 | Command publish success tidak membuktikan solenoid berhasil | Backend salah menyatakan locker terbuka | MQTT-02 sensor verification dan timeout operational policy | DISETUJUI; timeout PENDING |
| R-CORE-05 | Core/MQTT transport ownership tidak jelas | Duplicate subscriber/publisher atau credential berlebih | Finalisasi ownership Core vs Telemetry dan internal bridge contract | PENDING |
| R-CORE-06 | API-CORE-02 menulis Registry status tetapi command gagal | Administrative status vs physical mode tidak sinkron | Tetapkan ordering, recovery, dan error response semantics | PENDING |
| R-CORE-07 | Audit writer manual override belum ditentukan | Aksi sensitif tidak dapat diaudit lengkap | Tentukan Registry/Auth audit writer atau dedicated contract | PENDING |
| R-CORE-08 | Calculation API Billing belum tersedia | Tap Out belum dapat memakai tariff snapshot secara benar | Finalisasi internal billing calculation request/response | PENDING |
| R-CORE-09 | Tidak ada Core persistence/outbox | Restart dapat kehilangan orchestration retry state | Tentukan apakah synchronous/retry cukup atau perlu durable event store | PENDING |

# 22. Pending Decisions

| ID | Keputusan yang dibutuhkan | Alasan | Dampak | Status |
|---|---|---|---|---|
| CORE-P01 | MQTT client/subscriber/publisher ownership: Core langsung atau Telemetry bridge | General PRD menyebut Core orchestration, tetapi rancangan integrasi lain menempatkan MQTT connectivity di Telemetry | Menentukan dependency, secret, adapter, dan API internal | PENDING |
| CORE-P02 | Contract internal Billing untuk calculate bill dari session snapshot | INT-BIL-01 hanya membaca tarif saat ini; belum menjamin penggunaan tariffId snapshot dan perhitungan final | Memblokir implementasi Tap Out finansial yang final | PENDING |
| CORE-P03 | Internal Session force-close contract ke FORCE_CLOSED_ADMIN | Belum ada endpoint ID/payload yang disepakati | Memblokir API-CORE-01 active-session semantics | PENDING |
| CORE-P04 | Internal Registry locker status update contract | API-CORE-02 dimiliki Core pada API catalog, tetapi tabel `lockers` dimiliki Registry | Memblokir implementasi lintas-service tanpa direct DB access | PENDING |
| CORE-P05 | Audit writer untuk manual unlock/status change | ERD memiliki Registry/Auth audit table, tetapi writer manual override belum ditetapkan | Memblokir audit completion | PENDING |
| CORE-P06 | Ordering/recovery bila Session create berhasil tetapi START_SESSION publish gagal | Dapat meninggalkan ACTIVE session tanpa device action | Memerlukan compensation/retry procedure | PENDING |
| CORE-P07 | Ordering/recovery bila charge SUCCESS tetapi Session completion gagal | Mencegah debit ganda dan orphan completed payment | Memerlukan status reconciliation Card/Session | PENDING |
| CORE-P08 | Semantics `forceCompleteActiveSession=false` ketika ada active session | Request field ada tetapi behavior tidak ditentukan | Mempengaruhi manual unlock safety | PENDING |
| CORE-P09 | Confirm API-CORE-02 behavior jika Registry update sukses tetapi MQTT publish gagal | API schema belum mendefinisikan partial failure | Mempengaruhi operator response dan recovery | PENDING |
| CORE-P10 | Final contract untuk activeSession response dari INT-SES-01 | Core membutuhkan tariff snapshot, sessionId, owner, start/rental time, baseline meter | Mempengaruhi Tap Out orchestration | PENDING |
| CORE-P11 | Final final-meter transport and validation contract pada Tap Out | Field final reading perlu konsisten antara MQTT-01/device event dan Session/Telemetry | Memblokir billing energy final | PENDING |
| CORE-P12 | Config property names/values untuk internal URLs, timeout, dan MQTT transport | Detail operasional belum final | Config Server YAML | PENDING |
| CORE-P13 | Durable orchestration inbox/outbox atau synchronous baseline | Core tidak memiliki tabel bisnis atau durable state | Restart and delivery recovery | PENDING |
| CORE-P14 | Final timeout/criteria untuk mendeteksi physical door lock failure | Command publish bukan physical acknowledgement | OOS incident detection | PENDING |

# 23. Acceptance Criteria dan Definition of Done

Core Service PRD dianggap terpenuhi ketika:

- API-CORE-01 dan API-CORE-02 sesuai route, method, role, request, response, dan error dari API Schema.
- Tap classification selalu berdasarkan Registry + Session context.
- Tap In tidak memotong saldo dan tidak membuat duplicate session.
- Tap Out melakukan owner check, validasi meter, billing, atomic charge, session completion, stop command, receipt, dan analytics ingest sesuai kontrak final.
- Insufficient balance tidak mengubah saldo, tidak menyelesaikan session, dan tidak membuka locker.
- Charge/session partial failure memiliki reconciliation yang teruji dan tidak menyebabkan debit ganda.
- Manual force close tidak membuat charge dan menghasilkan `FORCE_CLOSED_ADMIN`/fee waiver sesuai contract final.
- Locker status update melewati Registry, tanpa direct DB write dari Core.
- MQTT QoS 1 duplicate ditangani idempotent; no application-level ACK requirement baru ditambahkan.
- Publish success tidak pernah diperlakukan sebagai physical lock/relay confirmation.
- Logs menggunakan Logback JSON + MDC dengan sensitive-data masking; trace/request correlation tersedia.
- Konfigurasi YAML diambil dari Spring Cloud Config; Core tidak mengambil secret langsung dari AWS Secrets Manager.
- Semua mandatory Core test matrix yang tidak terhalang pending contract lulus. Pending contract harus ditutup sebelum fitur terkait dinyatakan siap implementasi end-to-end.
- Tidak ada CI/CD atau deployment requirement dalam PRD ini.

# 24. Traceability dan Reconciliation Notes

| Artefak | Perlu perubahan | Catatan |
|---|---|---|
| API Schema | Ya | Pertahankan API-CORE-01/02; tambahkan/selaraskan internal force-close, Registry locker status update, Billing calculation, dan recovery/idempotency contracts setelah disetujui. |
| ERD v0.4 | Belum ada perubahan langsung | Core tidak memiliki tabel. Jika outbox/inbox/workflow persistence diputuskan, buat ERD revision dan owner table yang jelas. |
| Enum Catalog | Review sinkronisasi | Pastikan `TAP_IN`, `TAP_OUT`, TapResultCode, CommandAction, DisplayScreenType, HardwareTriggerEvent dan `CANCELLED_TIMEOUT` konsisten dengan keputusan baru. Jangan gunakan FULL_BATTERY/NO_LOAD/TOPUP/REFUND. |
| MQTT Catalog | Ya, hanya jika disetujui | Finalisasi transport owner dan validasi payload fields; jangan menambah field/topic sebelum katalog direvisi. |
| Registry PRD | Ya | Harus menyediakan internal contract status update yang digunakan API-CORE-02. |
| Session PRD | Ya | Harus menyediakan force-close contract dan contract status-reconciliation/active session detail. |
| Billing PRD | Ya | Harus menyediakan calculation contract berbasis tariff snapshot dan meter/rental inputs. |
| Card PRD | Review | Pastikan INT-CRD-02 idempotent replay/status reconciliation cukup untuk charge-success/session-fail case. |
| Telemetry PRD | Review | Tetapkan jalur hardware/tap message forwarding dan MQTT transport boundary bersama Core. |

## 24.1 Final Review Notes

1. PRD ini menetapkan Core sebagai orchestration owner, bukan database owner.
2. Semua tabel berada dalam satu database `cazka`, tetapi Core tidak query tabel service lain.
3. Public endpoint API-CORE-01/02 dipertahankan dari API Schema yang tersedia.
4. Internal API provider ditulis sesuai sumber yang tersedia; kontrak yang tidak tersedia tidak dibuat secara sepihak.
5. MQTT command/display tetap menggunakan MQTT-04/MQTT-05, QoS/retained sesuai catalog, tanpa application-level ACK khusus.
6. Urutan dan failure recovery untuk multi-service transaction memerlukan persetujuan lintas Core, Session, Billing, Card, Registry, dan Telemetry sebelum dianggap final implementation contract.

# 25. Glossary

| Istilah | Definisi |
|---|---|
| Orchestration | Koordinasi urutan use case lintas service tanpa mengambil alih kepemilikan data provider. |
| Tap event | Pesan RFID tap dari ESP32 melalui MQTT-01. |
| Tap In | Tap RFID yang memulai sesi baru. |
| Tap Out | Tap RFID oleh pemilik sesi untuk mengakhiri sesi dan membayar. |
| Session context | Data status/owner sesi dari Session Service untuk menentukan tindakan tap. |
| Device context | Data device/locker/station dan permission dari Registry. |
| Idempotency key | Identifier untuk mencegah pemrosesan operasi yang sama lebih dari sekali. |
| Command publish | Pengiriman message ke broker; bukan konfirmasi actuator fisik berhasil. |
| Hardware state | Status pintu/lock/relay/session yang dilaporkan ESP32 melalui MQTT-02. |
| Force close | Pengakhiran administratif sesi dengan `FORCE_CLOSED_ADMIN`, fee waiver, dan manual unlock. |
| OOS | `OUT_OF_SERVICE`; locker tidak menerima Tap baru. |
| Logical ownership | Batas kepemilikan tabel/domain per service dalam satu database fisik bersama. |
