# Fortress: Enterprise Digital Asset Custody System

![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-green)
![Web3j](https://img.shields.io/badge/Blockchain-Web3j-blue)
![Architecture](https://img.shields.io/badge/Architecture-Event--Driven-purple)
![License](https://img.shields.io/badge/License-MIT-lightgrey)

A production-grade blockchain custody system for monitoring Ethereum deposits (Native ETH & ERC-20) and executing automated asset settlements with enterprise security standards.

---

[//]: # ()
[//]: # (## Architecture)

[//]: # ()
[//]: # (```)

[//]: # (┌─────────────────────────────────────────────────────────────────────────────────┐)

[//]: # (│                              FORTRESS ARCHITECTURE                               │)

[//]: # (└─────────────────────────────────────────────────────────────────────────────────┘)

[//]: # ()
[//]: # (                            ┌──────────────────┐)

[//]: # (                            │    Ethereum      │)

[//]: # (                            │   Blockchain     │)

[//]: # (                            └────────┬─────────┘)

[//]: # (                                     │)

[//]: # (                    ┌────────────────┼────────────────┐)

[//]: # (                    │                │                │)

[//]: # (                    ▼                │                ▼)

[//]: # (        ┌───────────────────┐       │      ┌───────────────────┐)

[//]: # (        │   Block Scanner   │       │      │     Sweeper       │)

[//]: # (        │   ─────────────   │       │      │   ───────────     │)

[//]: # (        │ • Batch Fetching  │       │      │ • Balance Check   │)

[//]: # (        │ • Reorg Detection │       │      │ • Gas Estimation  │)

[//]: # (        │ • ERC-20 Decoder  │       │      │ • Nonce Manager   │)

[//]: # (        └─────────┬─────────┘       │      └─────────┬─────────┘)

[//]: # (                  │                 │                │)

[//]: # (                  │                 │                ▼)

[//]: # (                  │                 │      ┌───────────────────┐)

[//]: # (                  │                 │      │    KMS Service    │)

[//]: # (                  │                 │      │   ───────────     │)

[//]: # (                  │                 │      │ • Sign-Only API   │)

[//]: # (                  │                 │      │ • Zero Key Export │)

[//]: # (                  │                 │      └─────────┬─────────┘)

[//]: # (                  │                 │                │)

[//]: # (                  ▼                 │                │)

[//]: # (        ┌───────────────────┐      │                │)

[//]: # (        │     RabbitMQ      │      │                │)

[//]: # (        │   ───────────     │      │                │)

[//]: # (        │ • Deposit Events  │      │                │)

[//]: # (        │ • Topic Routing   │      │                │)

[//]: # (        └─────────┬─────────┘      │                │)

[//]: # (                  │                │                │)

[//]: # (                  ▼                │                │)

[//]: # (        ┌───────────────────┐      │                │)

[//]: # (        │    PostgreSQL     │◄─────┴────────────────┘)

[//]: # (        │   ───────────     │)

[//]: # (        │ • Asset Txns      │)

[//]: # (        │ • Block Pointer   │)

[//]: # (        │ • Nonce Tracker   │)

[//]: # (        └───────────────────┘)

[//]: # ()
[//]: # (─────────────────────────────────────────────────────────────────────────────────)

[//]: # ()
[//]: # (  INGESTION FLOW &#40;Left&#41;:                    SETTLEMENT FLOW &#40;Right&#41;:)

[//]: # (  Blockchain → Scanner → MQ → DB            DB → Sweeper → KMS → Blockchain)

[//]: # ()
[//]: # (─────────────────────────────────────────────────────────────────────────────────)

[//]: # (```)

[//]: # ()
[//]: # (---)

## Key Features

### 🔐 Zero-Trust Security Model
- **KMS Isolation**: Private keys never leave the KMS boundary
- **Sign-Only API**: Business layer receives only signature components (r, s, v)
- **No Key Export**: Hardware-backed key storage ready (HSM/Cloud KMS compatible)

### 🔄 Chain Reorganization Protection
- **Parent Hash Validation**: Detects reorgs by comparing block parent hashes
- **Automatic Rollback**: Marks affected transactions as `ROLLED_BACK`
- **Safe Block Pointer**: Rewinds scan position to last confirmed block
- **Split-Brain Prevention**: Ensures data consistency during chain forks

### ⛽ EIP-1559 Gas Optimization
- **Dynamic Fee Calculation**: `maxFeePerGas = baseFee × 2 + priorityFee`
- **Priority Fee Control**: Configurable tip for faster inclusion
- **Cost Efficiency**: Automatic refund of unused gas

### 🚀 High-Concurrency Architecture
- **Batch Block Fetching**: Process 10 blocks per RPC call
- **Atomic Nonce Management**: Pessimistic locking prevents nonce collisions
- **Circuit Breaker Pattern**: Resilience4j protects against RPC failures
- **Event-Driven Messaging**: RabbitMQ decouples ingestion from processing

---

## Tech Stack

| Component | Technology | Purpose |
|-----------|------------|---------|
| **Runtime** | Java 17, Spring Boot 3.2 | Application framework |
| **Blockchain** | Web3j 4.10 | Ethereum JSON-RPC client |
| **Resilience** | Resilience4j 2.2 | Circuit breaker, retry policies |
| **Database** | PostgreSQL 15 / H2 | Persistent storage |
| **Messaging** | RabbitMQ 3.12 | Async event publishing |
| **Containerization** | Docker, Docker Compose | Deployment orchestration |

---

## Quick Start

### One-Line Launch

```bash
docker-compose up -d && mvn spring-boot:run
```

### Step-by-Step Setup

**1. Start Infrastructure**
```bash
docker-compose up -d
```

**2. Configure Ethereum RPC** (edit `application.properties`)
```properties
web3j.client-address=https://mainnet.infura.io/v3/YOUR_KEY
```

**3. Run Application**
```bash
mvn spring-boot:run
```

**4. Verify**
- H2 Console: http://localhost:8080/h2-console
- RabbitMQ Management: http://localhost:15672 (fortress/fortress_secret)

---

## Configuration

### Core Settings

```properties
# Scanner Configuration
fortress.scanner.batch-size=10              # Blocks per batch
fortress.scanner.confirmations-required=12  # Confirmation depth
fortress.scanner.poll-interval-ms=12000     # Polling interval

# Sweeper Configuration
fortress.sweeper.cron=0 0 * * * *           # Hourly sweep
fortress.sweeper.treasury-address=0x...     # Destination wallet
fortress.sweeper.min-sweep-threshold-wei=100000000000000000  # 0.1 ETH
```

### Database Profiles

```properties
# Development (H2 - Default)
spring.datasource.url=jdbc:h2:mem:fortress

# Production (PostgreSQL)
spring.datasource.url=jdbc:postgresql://localhost:5432/fortress
```

[//]: # (---)

[//]: # ()
[//]: # (## Project Structure)

[//]: # ()
[//]: # (```)

[//]: # (src/main/java/com/fortress/)

[//]: # (├── FortressApplication.java          # Entry point)

[//]: # (├── config/)

[//]: # (│   ├── Web3jConfig.java              # Web3j bean configuration)

[//]: # (│   ├── RabbitMQConfig.java           # Message queue setup)

[//]: # (│   └── Resilience4jConfig.java       # Circuit breaker config)

[//]: # (├── domain/)

[//]: # (│   ├── entity/                       # JPA entities)

[//]: # (│   │   ├── CustodyWallet.java)

[//]: # (│   │   ├── AssetTransaction.java)

[//]: # (│   │   ├── BlockPointer.java)

[//]: # (│   │   └── NonceTracker.java)

[//]: # (│   └── repository/                   # Data access layer)

[//]: # (├── scanner/)

[//]: # (│   ├── BlockScannerService.java      # Block polling orchestrator)

[//]: # (│   ├── BlockProcessingService.java   # Transaction processing)

[//]: # (│   ├── Erc20Decoder.java             # ERC-20 log parser)

[//]: # (│   └── ReorgHandler.java             # Chain reorg logic)

[//]: # (├── settlement/)

[//]: # (│   ├── SweeperService.java           # Scheduled asset sweep)

[//]: # (│   ├── GasStationService.java        # EIP-1559 fee calculator)

[//]: # (│   ├── NonceManager.java             # Atomic nonce allocation)

[//]: # (│   └── TransactionBuilder.java       # Raw transaction builder)

[//]: # (├── security/)

[//]: # (│   ├── KmsService.java               # Signing interface)

[//]: # (│   └── MockKmsService.java           # Development HSM mock)

[//]: # (└── messaging/)

[//]: # (    ├── DepositEvent.java             # Event payload)

[//]: # (    └── DepositEventPublisher.java    # RabbitMQ publisher)

[//]: # (```)

---

## API Reference

### Deposit Event Schema

Published to `fortress.deposit.{eth|erc20}.{symbol}`:

```json
{
  "transactionId": "uuid",
  "txHash": "0x...",
  "logIndex": 0,
  "walletAddress": "0x...",
  "walletLabel": "Hot Wallet 1",
  "tokenAddress": null,
  "tokenSymbol": "ETH",
  "decimals": 18,
  "rawAmount": "1000000000000000000",
  "fromAddress": "0x...",
  "blockNumber": 19000000,
  "detectedAt": "2024-01-01T00:00:00Z"
}
```

---

## Testing

```bash
# Run all tests
mvn test

# Run integration tests only
mvn test -Dtest=BlockScannerServiceIntegrationTest
```

---

## License

MIT License - See [LICENSE](LICENSE) for details.

---