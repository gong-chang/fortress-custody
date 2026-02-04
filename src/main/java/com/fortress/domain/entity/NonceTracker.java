package com.fortress.domain.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "nonce_trackers")
public class NonceTracker {

    @Id
    @Column(length = 42)
    private String address;

    @Column(nullable = false)
    private Long currentNonce;

    public NonceTracker() {
    }

    public NonceTracker(String address, Long currentNonce) {
        this.address = address;
        this.currentNonce = currentNonce;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public Long getCurrentNonce() {
        return currentNonce;
    }

    public void setCurrentNonce(Long currentNonce) {
        this.currentNonce = currentNonce;
    }
}
