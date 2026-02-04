package com.fortress.domain.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "block_pointers")
public class BlockPointer {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(nullable = false)
    private Long blockNumber;

    @Column(nullable = false, length = 66)
    private String blockHash;

    public BlockPointer() {
        this.id = SINGLETON_ID;
    }

    public BlockPointer(Long blockNumber, String blockHash) {
        this.id = SINGLETON_ID;
        this.blockNumber = blockNumber;
        this.blockHash = blockHash;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getBlockNumber() {
        return blockNumber;
    }

    public void setBlockNumber(Long blockNumber) {
        this.blockNumber = blockNumber;
    }

    public String getBlockHash() {
        return blockHash;
    }

    public void setBlockHash(String blockHash) {
        this.blockHash = blockHash;
    }
}
