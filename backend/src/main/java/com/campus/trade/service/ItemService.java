package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Transactional
public class ItemService {
    private static final Set<ItemStatus> EDITABLE =
            EnumSet.of(
                    ItemStatus.DRAFT, ItemStatus.REJECTED, ItemStatus.LISTED, ItemStatus.DELISTED);
    private static final Set<ItemStatus> ACTIVE =
            EnumSet.of(ItemStatus.LISTED, ItemStatus.RESERVED);
    private final RestockService restocks;
    private final ItemRepository items;
    private final CategoryRepository categories;
    private final FavoriteRepository favorites;
    private final ReviewRepository reviews;
    private final AuditRepository audits;
    private final ItemImageRepository images;
    private final OrderRepository orders;
    private final StateHistory history;
    private final com.campus.trade.notify.OutboxWriter notices;
    private final ItemMediaStore media;
    private final UserRepository users;
    private final ObjectMapper json;
    private final BigDecimal minPrice;
    private final BigDecimal maxPrice;
    private final int activeLimit;

    public ItemService(
            RestockService restocks,
            ItemRepository items,
            CategoryRepository categories,
            FavoriteRepository favorites,
            ReviewRepository reviews,
            AuditRepository audits,
            ItemImageRepository images,
            OrderRepository orders,
            StateHistory history,
            com.campus.trade.notify.OutboxWriter notices,
            ItemMediaStore media,
            UserRepository users,
            ObjectMapper json,
            @Value("${item.price-min}") BigDecimal minPrice,
            @Value("${item.price-max}") BigDecimal maxPrice,
            @Value("${item.max-active-per-user}") int activeLimit) {
        this.restocks = restocks;
        this.items = items;
        this.categories = categories;
        this.favorites = favorites;
        this.reviews = reviews;
        this.audits = audits;
        this.images = images;
        this.orders = orders;
        this.history = history;
        this.notices = notices;
        this.media = media;
        this.users = users;
        this.json = json;
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.activeLimit = activeLimit;
    }

    public List<Item> search(MarketSearch filters) {
        List<Item> result = items.findAll(filters.listedItems());
        addSellerProfiles(result);
        return result;
    }

    public record MarketPage(List<Item> items, long total, int page, int pageSize) {}

    public MarketPage searchPage(MarketSearch filters, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100 || (long) (page - 1) * pageSize > Integer.MAX_VALUE)
            throw BusinessError.input("页码必须大于零且在有效范围内，每页可显示 1 至 100 件商品");
        var result = items.findAll(filters.listedItems(), org.springframework.data.domain.PageRequest.of(page - 1, pageSize));
        addSellerProfiles(result.getContent());
        return new MarketPage(result.getContent(), result.getTotalElements(), page, pageSize);
    }

    private void addSellerProfiles(List<Item> result) {
        if (result.isEmpty()) return;
        Set<String> ids = new HashSet<>();
        result.forEach(item -> ids.add(item.getSellerId()));
        var sellers = users.publicProfiles(ids);
        var trades = new HashMap<String, Long>();
        orders.completedTradeCounts(ids).forEach(count -> trades.put(count.getAccountId(), count.getTotal()));
        var ratings = new HashMap<String, ReviewRepository.RatingSummary>();
        for (var summary : reviews.receivedRatings(ids)) ratings.put(summary.getAccountId(), summary);
        for (Item item : result) {
            item.setSellerCompletedTrades(trades.getOrDefault(item.getSellerId(), 0L));
            var rating = ratings.get(item.getSellerId());
            if (rating != null) {
                item.setSellerRatingDistribution(List.of(rating.getOneStar(), rating.getTwoStars(),
                        rating.getThreeStars(), rating.getFourStars(), rating.getFiveStars()));
                item.setSellerReviewCount(rating.getReviewCount());
                item.setSellerAverageRating(rating.getAverageRating());
            }
            var seller = sellers.get(item.getSellerId());
            if (seller != null) {
                item.setSellerNickname(seller.getNickname());
                item.setSellerCollege(seller.getCollege());
            }
        }
    }

    public List<Category> categories() {
        return categories.findByActiveTrueOrderBySortOrderAsc();
    }

    public List<Item> mine(String seller) {
        return items.findBySellerIdOrderByCreatedAtDesc(seller);
    }

    public Item get(String id) {
        Item item = locked(id);
        ItemVisibility.requireListed(item);
        item.setViewCount(item.getViewCount() + 1);
        item.setMinimumOfferPrice(minPrice);
        addSellerProfiles(List.of(item));
        audits.lastApproval(id).ifPresent(item::setLastApprovedAt);
        return item;
    }

    public Item create(String seller, ItemRequest request) {
        verifiedSeller(seller);
        Item item = new Item();
        item.setSellerId(seller);
        apply(item, request);
        items.save(item);
        history.record("ITEM", item.getId(), null, "DRAFT", seller, null);
        return item;
    }

    public Item edit(String id, String seller, ItemRequest request) {
        Item item = editable(id, seller);
        BigDecimal oldPrice = item.getPrice();
        ItemRequest previousTerms = termsAtPrice(item, oldPrice);
        apply(item, request);
        if (item.getStatus() == ItemStatus.LISTED) {
            validateFields(item);
            boolean priceChanged = oldPrice.compareTo(item.getPrice()) != 0;
            boolean detailsChanged = !previousTerms.equals(termsAtPrice(item, oldPrice));
            if (priceChanged && detailsChanged) {
                queue(item, seller);
            } else if (priceChanged || detailsChanged) {
                history.record("ITEM", id, "LISTED", "LISTED", seller, "商品交易条件已更新");
                if (priceChanged) {
                    notifyPriceChanges(item, UUID.randomUUID().toString());
                    if (item.getPrice().compareTo(oldPrice) < 0) restocks.notifyMatches(item);
                }
            }
        }
        return item;
    }

    private static ItemRequest termsAtPrice(Item item, BigDecimal price) {
        return new ItemRequest(item.getCategoryId(), item.getTitle(), item.getDescription(), price,
                item.getItemCondition(), item.getDeliveryMethod());
    }

    private void apply(Item item, ItemRequest request) {
        BigDecimal price = request.price();
        if (price != null) {
            if (price.scale() > 2 || price.compareTo(minPrice) < 0 || price.compareTo(maxPrice) > 0)
                throw BusinessError.rule("价格须在 " + minPrice + " 至 " + maxPrice + " 元之间，最多两位小数");
            price = price.setScale(2);
        }
        String category = clean(request.categoryId());
        if (category != null && categories.findById(category).filter(Category::isActive).isEmpty())
            throw BusinessError.input("商品分类不存在");
        item.setCategoryId(category);
        item.setTitle(clean(request.title()));
        item.setDescription(clean(request.description()));
        item.setPrice(price);
        item.setItemCondition(request.itemCondition());
        item.setDeliveryMethod(request.deliveryMethod());
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private Item locked(String id) {
        return items.findByIdForUpdate(id).orElseThrow(() -> BusinessError.missing("商品不存在"));
    }

    private Item owned(String id, String seller) {
        verifiedSeller(seller);
        Item item = locked(id);
        if (!item.getSellerId().equals(seller)) throw BusinessError.forbidden("仅卖家本人可操作");
        return item;
    }

    private Item editable(String id, String seller) {
        Item item = owned(id, seller);
        if (!EDITABLE.contains(item.getStatus())) throw BusinessError.conflict("商品当前不可编辑");
        return item;
    }

    private void verifiedSeller(String seller) {
        // 所有增加在售数量的操作都先锁卖家行，同一卖家不同商品的审核因此串行计数。
        UserAccount account = users.lockAccount(seller).orElse(null);
        if (account == null
                || account.getAccountStatus() != AccountStatus.ACTIVE
                || account.getRole() != Role.STUDENT
                || account.getVerificationStatus() != VerificationStatus.VERIFIED)
            throw BusinessError.forbidden("仅已认证且可用的学生账号可发布商品");
    }

    private void checkCapacity(Item item) {
        if (items.countBySellerIdAndStatusIn(item.getSellerId(), ACTIVE) >= activeLimit)
            throw BusinessError.rule("已达到在售与预订商品上限");
    }

    private void validateFields(Item item) {
        if (item.getTitle() == null
                || item.getTitle().length() < 4
                || item.getDescription() == null
                || item.getPrice() == null
                || item.getItemCondition() == null
                || item.getDeliveryMethod() == null
                || item.getCategoryId() == null
                || categories.findById(item.getCategoryId()).filter(Category::isActive).isEmpty())
            throw BusinessError.input("请填写分类、至少四字的标题、描述、价格、成色及交付方式");
    }

    private void queue(Item item, String actor) {
        validateFields(item);
        List<ItemImage> photos = images.findByItemIdOrderByPosition(item.getId());
        if (photos.isEmpty() || photos.size() > 9) throw BusinessError.rule("提交审核需要 1 至 9 张图片");
        if (item.getStatus() != ItemStatus.LISTED) checkCapacity(item);
        if (item.getStatus() == ItemStatus.REJECTED
                && fingerprint(item, photos).equals(item.getRejectedDigest()))
            throw BusinessError.rule("请按驳回原因修改后再提交");
        item.setRejectReason(null);
        item.setClaimedBy(null);
        item.setPublishedAt(LocalDateTime.now());
        transition(item, ItemStatus.PENDING_REVIEW, actor, null);
    }

    private String fingerprint(Item item, List<ItemImage> photos) {
        try {
            var fields =
                    Arrays.asList(
                            item.getCategoryId(),
                            item.getTitle(),
                            item.getDescription(),
                            item.getPrice(),
                            item.getItemCondition(),
                            item.getDeliveryMethod(),
                            photos.stream().map(ItemImage::getDigest).toList());
            return ImageContent.hash(json.writeValueAsBytes(fields));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void transition(Item item, ItemStatus next, String actor, String reason) {
        history.record("ITEM", item.getId(), item.getStatus().name(), next.name(), actor, reason);
        item.setStatus(next);
    }

    public Item submit(String id, String seller) {
        Item item = owned(id, seller);
        if (!EnumSet.of(ItemStatus.DRAFT, ItemStatus.REJECTED, ItemStatus.DELISTED)
                .contains(item.getStatus())) throw BusinessError.conflict("当前状态无法送审");
        queue(item, seller);
        return item;
    }

    public Item onShelf(String id, String seller) {
        Item item = owned(id, seller);
        if (item.getStatus() != ItemStatus.DELISTED) throw BusinessError.conflict("仅已下架商品可重新上架");
        queue(item, seller);
        return item;
    }

    public Item offShelf(String id, String seller) {
        Item item = owned(id, seller);
        if (item.getStatus() != ItemStatus.LISTED
                || orders.existsByItemIdAndStatusIn(
                        id,
                        List.of(OrderStatus.PENDING_SELLER_CONFIRM, OrderStatus.PENDING_HANDOVER,
                                OrderStatus.RETURNING, OrderStatus.DISPUTED)))
            throw BusinessError.conflict("当前商品状态或在途订单不允许下架");
        transition(item, ItemStatus.DELISTED, seller, null);
        return item;
    }

    private boolean isReviewer(String actor) {
        UserAccount account = actor == null ? null : users.findById(actor).orElse(null);
        return account != null
                && account.getAccountStatus() == AccountStatus.ACTIVE
                && account.getRole() == Role.AUDITOR;
    }

    public List<Item> pending(String actor) {
        if (!isReviewer(actor)) throw BusinessError.forbidden("仅审核员可查看待审队列");
        return items.findByStatusOrderByCreatedAtDesc(ItemStatus.PENDING_REVIEW);
    }

    private Item reviewable(String id, String actor, Long expectedVersion, boolean approving) {
        if (!isReviewer(actor)) throw BusinessError.forbidden("仅审核员可处理");
        if (expectedVersion == null || expectedVersion < 0) throw BusinessError.input("请提供待审商品版本");
        if (approving) {
            // 只查询不可变的卖家 ID，按账号、商品的顺序加锁后再读取待审状态。
            verifiedSeller(items.sellerIdOf(id).orElseThrow(() -> BusinessError.missing("商品不存在")));
        }
        Item item = locked(id);
        if (item.getVersion() != expectedVersion) throw BusinessError.conflict("商品已更新，请刷新后重新审核");
        if (item.getSellerId().equals(actor)) throw BusinessError.forbidden("禁止审核本人商品");
        if (item.getStatus() != ItemStatus.PENDING_REVIEW)
            throw BusinessError.conflict("商品不在待审核状态");
        if (item.getClaimedBy() != null && !actor.equals(item.getClaimedBy()))
            throw BusinessError.conflict("已由其他审核员领取");
        return item;
    }

    public Item claim(String id, String actor, Long expectedVersion) {
        Item item = reviewable(id, actor, expectedVersion, false);
        item.setClaimedBy(actor);
        return item;
    }

    public Item audit(String id, String actor, AuditRequest request) {
        Item item = reviewable(id, actor, request.expectedVersion(), request.approved());
        if (!actor.equals(item.getClaimedBy())) throw BusinessError.conflict("请先领取审核任务");
        String reason = request.approved() ? null : clean(request.rejectReason());
        if (!request.approved() && (reason == null || reason.length() > 255))
            throw BusinessError.input("请填写不超过 255 字的驳回理由");
        if (request.approved()) {
            checkCapacity(item);
            item.setListedAt(LocalDateTime.now());
        } else {
            item.setRejectedDigest(fingerprint(item, images.findByItemIdOrderByPosition(id)));
        }
        item.setClaimedBy(null);
        item.setRejectReason(reason);
        transition(
                item, request.approved() ? ItemStatus.LISTED : ItemStatus.REJECTED, actor, reason);
        AuditRecord record = new AuditRecord();
        record.setItemId(id);
        record.setAuditorId(actor);
        record.setApproved(request.approved());
        record.setRejectReason(reason);
        if (!request.approved()) {
            try { record.setRejectedSnapshot(json.writeValueAsString(snapshot(item))); }
            catch (JsonProcessingException e) { throw new IllegalStateException("无法保存审核对照", e); }
        }
        audits.save(record);
        if (request.approved()) {
            notifyPriceChanges(item, record.getId());
            restocks.notifyMatches(item);
        }
        return item;
    }

    public record ListingSnapshot(String title, BigDecimal price, String description, String categoryId,
                                  ItemCondition itemCondition, DeliveryMethod deliveryMethod, List<String> photos) {}
    public record ReviewComparison(String reason, ListingSnapshot previous, ListingSnapshot current, Map<String,String> photoUrls) {}

    private ListingSnapshot snapshot(Item item) {
        return new ListingSnapshot(item.getTitle(), item.getPrice(), item.getDescription(), item.getCategoryId(),
                item.getItemCondition(), item.getDeliveryMethod(), images.findByItemIdOrderByPosition(item.getId())
                        .stream().map(ItemImage::getDigest).toList());
    }

    public ReviewComparison comparison(String id, String actor, long version) {
        Item item = reviewable(id, actor, version, false);
        var last = audits.findFirstByItemIdOrderByCreatedAtDescIdDesc(id).orElse(null);
        if (last == null || last.isApproved()) return new ReviewComparison(null, null, null, Map.of());
        if (last.getRejectedSnapshot() == null) return new ReviewComparison(last.getRejectReason(), null, null, Map.of());
        ListingSnapshot previous;
        try { previous = json.readValue(last.getRejectedSnapshot(), ListingSnapshot.class); }
        catch (JsonProcessingException e) { throw new IllegalStateException("无法读取上次审核记录", e); }
        var current = snapshot(item);
        Map<String,String> urls = new HashMap<>();
        for (var photo : previous.photos()) urls.computeIfAbsent(photo, media::url);
        for (var photo : current.photos()) urls.computeIfAbsent(photo, media::url);
        return new ReviewComparison(last.getRejectReason(), previous, current, urls);
    }

    public record ImageLink(String id, String url) {}

    public List<ImageLink> imageLinks(String id, String actor) {
        Item item = items.findById(id).orElseThrow(() -> BusinessError.missing("商品不存在"));
        if (!ItemVisibility.listed(item)
                && !item.getSellerId().equals(actor)
                && !(item.getStatus() == ItemStatus.PENDING_REVIEW && isReviewer(actor)))
            throw BusinessError.forbidden("无权查看该商品图片");
        return images.findByItemIdOrderByPosition(id).stream()
                .map(photo -> new ImageLink(photo.getId(), media.url(photo.getDigest())))
                .toList();
    }

    public String addImage(String id, String seller, MultipartFile file) {
        Item item = editable(id, seller);
        var current = images.findByItemIdOrderByPosition(id);
        var content = ImageContent.read(file);
        for (ItemImage photo : current) {
            if (photo.getDigest().equals(content.digest())) return photo.getId();
        }
        if (current.size() >= 9) throw BusinessError.rule("每件商品最多 9 张图片");
        media.put(content.digest(), content.type(), content.bytes());
        int position = current.isEmpty() ? 0 : current.get(current.size() - 1).getPosition() + 1;
        var photo = images.save(new ItemImage(id, content.digest(), content.type(), position));
        if (item.getStatus() == ItemStatus.LISTED) queue(item, seller);
        return photo.getId();
    }

    public void removeImage(String id, String seller, String photoId) {
        Item item = editable(id, seller);
        ItemImage photo =
                images.findById(photoId)
                        .filter(p -> p.getItemId().equals(id))
                        .orElseThrow(() -> BusinessError.missing("图片不存在"));
        images.delete(photo);
        if (item.getStatus() == ItemStatus.LISTED) queue(item, seller);
    }

    public void favorite(String user, String id) {
        // 与商品上下架及同一商品的收藏操作串行，重复请求不会生成两条收藏。
        Item item = ItemVisibility.requireListed(locked(id));
        if (favorites.findByUserIdAndItemId(user, id).isEmpty()) {
            Favorite favorite = new Favorite(user, id);
            favorite.setWatchedPrice(item.getPrice());
            favorites.save(favorite);
        }
    }

    public void unfavorite(String user, String id) {
        locked(id);
        favorites.findByUserIdAndItemId(user, id).ifPresent(favorites::delete);
    }

    public void setPriceAlerts(String user, String id, boolean enabled) {
        Item item = locked(id);
        var favorite = favorites.findByUserIdAndItemId(user, id).orElseThrow(() -> BusinessError.missing("收藏不存在"));
        if (!enabled) favorite.setWatchedPrice(null);
        else if (favorite.getWatchedPrice() == null) favorite.setWatchedPrice(ItemVisibility.requireListed(item).getPrice());
    }

    private void notifyPriceChanges(Item item, String occurrence) {
        for (var favorite : favorites.findByItemIdAndWatchedPriceIsNotNull(item.getId())) {
            var previous = favorite.getWatchedPrice();
            if (item.getPrice().compareTo(previous) < 0) {
                notices.notifyOnce("FAVORITE_PRICE_DROP", "ITEM", item.getId(), favorite.getUserId(), occurrence,
                        "收藏商品降价了", item.getTitle() + "：¥" + previous.toPlainString() + " → ¥" + item.getPrice().toPlainString());
            }
            favorite.setWatchedPrice(item.getPrice());
        }
    }

    public record FavoriteView(String id, String userId, String itemId, LocalDateTime createdAt,
                               ItemStatus status, Item item, boolean priceAlerts) {}

    public List<FavoriteView> favorites(String user) {
        List<Favorite> saved = favorites.findByUserIdOrderByCreatedAtDescIdDesc(user);
        var byId = new HashMap<String, Item>();
        var visible = new ArrayList<Item>();
        for (Item item : items.findAllById(saved.stream().map(Favorite::getItemId).toList())) {
            byId.put(item.getId(), item);
            if (ItemVisibility.listed(item)) visible.add(item);
        }
        addSellerProfiles(visible);
        return saved.stream().map(favorite -> {
            Item item = byId.get(favorite.getItemId());
            // 失效收藏仍可移除，但商品离开公开集市后不再返回描述和图片等详情。
            return new FavoriteView(favorite.getId(), favorite.getUserId(), favorite.getItemId(),
                    favorite.getCreatedAt(), item.getStatus(), ItemVisibility.listed(item) ? item : null,
                    favorite.getWatchedPrice() != null);
        }).toList();
    }
}
