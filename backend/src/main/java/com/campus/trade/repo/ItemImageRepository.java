package com.campus.trade.repo;

import com.campus.trade.domain.ItemImage;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ItemImageRepository extends JpaRepository<ItemImage, String> {
    List<ItemImage> findByItemIdOrderByPosition(String itemId);
}
