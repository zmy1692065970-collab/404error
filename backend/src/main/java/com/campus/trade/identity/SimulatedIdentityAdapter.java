package com.campus.trade.identity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.identity.mode", havingValue = "simulated")
public class SimulatedIdentityAdapter implements CampusIdentityAdapter {
    private static final Claims FIXTURE = new Claims("20260001", "陈同学", "计算机学院");

    public Result check(String ticket, Claims expected) {
        return FIXTURE.equals(expected) && "S1-DEMO-20260001".equals(ticket)
                ? Result.APPROVED
                : Result.INVALID;
    }

    public String source() {
        return "SIMULATED";
    }
}
