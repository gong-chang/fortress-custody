package com.fortress.domain.repository;

import com.fortress.domain.entity.NonceTracker;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface NonceTrackerRepository extends JpaRepository<NonceTracker, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM NonceTracker n WHERE n.address = :address")
    Optional<NonceTracker> findByAddressForUpdate(@Param("address") String address);
}
