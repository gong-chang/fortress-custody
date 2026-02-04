# Fortress: Enterprise Digital Asset Custody System

![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.x-green)
![Web3j](https://img.shields.io/badge/Blockchain-Web3j-blue)
![Docker](https://img.shields.io/badge/Deployment-Docker-2496ED)
![License](https://img.shields.io/badge/License-MIT-lightgrey)

**Fortress** is a high-performance, MPC-compatible blockchain infrastructure designed for institutional digital asset custody. It provides secure asset monitoring, automated sweeping, and bank-grade transaction signing mechanisms for **Ethereum** and **EVM-compatible chains** (Sepolia, BSC, Polygon).

Unlike standard indexers, Fortress is engineered to handle **Chain Reorganizations (Split-Brain scenarios)**, optimize gas fees using **EIP-1559**, and ensure zero-trust security via **Offline KMS Signing**.

---

## 🏗 System Architecture

The system follows an **Event-Driven Microservices Architecture**, decoupling the Ingestion Layer from the Settlement Layer via RabbitMQ.

```mermaid
graph TD
    subgraph External["Blockchain Layer"]
        Node[RPC Node (Infura/Alchemy)]
    end

    subgraph Core["Fortress Core"]
        Scanner[Block Scanner Service]
        Decoder[ERC-20 / ABI Decoder]
        Reorg[Reorg Handler]
        Sweeper[Settlement Engine]
        Broadcaster[Tx Broadcaster]
    end

    subgraph Security["Secure Zone (Zero Trust)"]
        KMS[Mock KMS / HSM]
    end

    subgraph Data["Persistence Layer"]
        DB[(PostgreSQL)]
        MQ((RabbitMQ))
        Redis[(Nonce Cache)]
    end

    %% Flows
    Node -->|Batch JSON-RPC| Scanner
    Scanner -->|Log Data| Decoder
    Decoder -->|Parsed Tx| DB
    Scanner -->|New Block Event| Reorg
    Reorg -->|Rollback Dirty Data| DB
    
    Scanner -->|Deposit Event| MQ
    
    Sweeper -->|Fetch Balance| DB
    Sweeper -->|Raw Tx Hash| KMS
    KMS -->|Signature (R,S,V)| Broadcaster
    Broadcaster -->|Signed Tx| Node