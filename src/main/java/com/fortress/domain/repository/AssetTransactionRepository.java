package com.fortress.domain.repository;

import com.fortress.domain.entity.AssetTransaction;
import com.fortress.domain.entity.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AssetTransactionRepository extends JpaRepository<AssetTransaction, UUID> {

    Optional<AssetTransaction> findByTxHashAndLogIndex(String txHash, Integer logIndex);

    boolean existsByTxHashAndLogIndex(String txHash, Integer logIndex);

    List<AssetTransaction> findByStatus(TransactionStatus status);

    List<AssetTransaction> findByBlockNumberGreaterThanEqual(Long blockNumber);

    @Modifying
    @Query("DELETE FROM AssetTransaction t WHERE t.blockNumber >= :blockNumber")
    int deleteByBlockNumberGreaterThanEqual(@Param("blockNumber") Long blockNumber);

    @Modifying
    @Query("UPDATE AssetTransaction t SET t.status = :status WHERE t.blockNumber >= :blockNumber")
    int updateStatusByBlockNumberGreaterThanEqual(
            @Param("blockNumber") Long blockNumber,
            @Param("status") TransactionStatus status);

    @Query("SELECT t FROM AssetTransaction t WHERE t.wallet.address = :address AND t.status = :status")
    List<AssetTransaction> findByWalletAddressAndStatus(
            @Param("address") String address,
            @Param("status") TransactionStatus status);
}
