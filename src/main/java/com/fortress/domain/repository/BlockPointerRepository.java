package com.fortress.domain.repository;

import com.fortress.domain.entity.BlockPointer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface BlockPointerRepository extends JpaRepository<BlockPointer, Long> {

    default BlockPointer getSingleton() {
        return findById(BlockPointer.SINGLETON_ID).orElse(null);
    }
}
