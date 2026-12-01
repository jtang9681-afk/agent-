package com.heartharbor.agent.repository;

import com.heartharbor.agent.domain.UserMemoryItem;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 用户画像记忆的数据访问接口。
 */
public interface UserMemoryItemRepository extends JpaRepository<UserMemoryItem, Long> {

    List<UserMemoryItem> findTop12ByUser_IdOrderByUpdatedAtDesc(Long userId);

    List<UserMemoryItem> findByUser_IdOrderByUpdatedAtDesc(Long userId);
}
