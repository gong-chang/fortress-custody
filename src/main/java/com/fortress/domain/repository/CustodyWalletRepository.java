package com.fortress.domain.repository;

import com.fortress.domain.entity.CustodyWallet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public interface CustodyWalletRepository extends JpaRepository<CustodyWallet, UUID> {

    Optional<CustodyWallet> findByAddressIgnoreCase(String address);

    boolean existsByAddressIgnoreCase(String address);

    @Query("SELECT LOWER(w.address) FROM CustodyWallet w")
    Set<String> findAllAddressesLowerCase();

    List<CustodyWallet> findByAddressInIgnoreCase(List<String> addresses);
}
