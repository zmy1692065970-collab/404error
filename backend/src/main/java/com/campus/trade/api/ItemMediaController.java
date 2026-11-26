package com.campus.trade.api;

import com.campus.trade.service.ItemService;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/items/{id}/images")
public class ItemMediaController {
    private final ItemService items;

    public ItemMediaController(ItemService items) {
        this.items = items;
    }

    @GetMapping
    public ApiResponse<?> images(@PathVariable String id, Authentication actor) {
        return ApiResponse.ok(items.imageLinks(id, actor == null ? null : actor.getName()));
    }

    @PostMapping(consumes = "multipart/form-data")
    public ApiResponse<?> upload(
            @PathVariable String id, @RequestParam MultipartFile file, Authentication actor) {
        return ApiResponse.ok(Map.of("id", items.addImage(id, actor.getName(), file)));
    }

    @DeleteMapping("/{imageId}")
    public ApiResponse<?> remove(
            @PathVariable String id, @PathVariable String imageId, Authentication actor) {
        items.removeImage(id, actor.getName(), imageId);
        return ApiResponse.ok();
    }
}
