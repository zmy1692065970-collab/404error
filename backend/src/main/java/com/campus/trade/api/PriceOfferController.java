package com.campus.trade.api;

import com.campus.trade.service.OrderRequests;
import com.campus.trade.service.PriceOffers;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/price-offers")
public class PriceOfferController {
    public record Proposal(@NotNull @DecimalMin("0.01") @Digits(integer=8,fraction=2) BigDecimal amount) {}
    public record Decision(@NotNull Boolean accept) {}
    private final PriceOffers offers;
    private final OrderRequests requests;

    public PriceOfferController(PriceOffers offers, OrderRequests requests) {
        this.offers = offers;
        this.requests = requests;
    }

    @GetMapping("/pending-for-me")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> pending(Authentication actor) {
        return ApiResponse.ok(offers.pending(actor.getName()));
    }

    @GetMapping("/{itemId}")
    @PreAuthorize("hasAuthority('TRADE_HISTORY')")
    public ApiResponse<?> list(@PathVariable String itemId, Authentication actor) {
        return ApiResponse.ok(offers.list(itemId, actor.getName()));
    }

    @PostMapping("/{itemId}")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> submit(@PathVariable String itemId, Authentication actor, @Valid @RequestBody Proposal body,
                                @RequestHeader(value="Idempotency-Key", required=false) String key) {
        String buyer = actor.getName();
        return ApiResponse.ok(requests.run(buyer,key,"price-offer",Map.of("itemId",itemId,"amount",body.amount()),
                () -> Map.of("id",offers.submit(itemId,buyer,body.amount()))));
    }

    @PutMapping("/{itemId}/{offerId}")
    @PreAuthorize("hasAuthority('TRADE_CREATE')")
    public ApiResponse<?> decide(@PathVariable String itemId, @PathVariable String offerId, Authentication actor,
                                @Valid @RequestBody Decision body) {
        offers.decide(itemId,actor.getName(),offerId,body.accept());
        return ApiResponse.ok();
    }
}
