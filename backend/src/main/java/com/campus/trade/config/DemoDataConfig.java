package com.campus.trade.config;

import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.math.BigDecimal;

/**
 * 演示数据初始化：仅在 demo profile 下生效。
 * 库里已有用户时直接跳过，所以重启不会重复灌数据；H2 内存库每次重启都是空库，因此每次都会重新种一遍。
 */
@Configuration
@Profile("demo")
public class DemoDataConfig
{
    /**
     * 造一批可直接登录的演示账号（管理员/审核员/两个学生）与一个在售商品，
     * 密码统一为明文规范里的 admin123 / audit123 / demo123，落库前经 BCrypt 加密。
     */
    @Bean
    CommandLineRunner seed(UserRepository users, CategoryRepository categories, ItemRepository items, PasswordEncoder encoder)
    {
        return args ->
        {
            if (users.count() > 0)
                return;
            Category books = categories.save(new Category("cat-textbook", "教材", 1));
            categories.save(new Category("cat-electronics", "电子产品", 2));
            users.save(new UserAccount("90000001", "平台管理员", "管理员", "学生处", encoder.encode("admin123"), Role.ADMIN));
            users.save(new UserAccount("90000002", "审核员", "审核员", "学生处", encoder.encode("audit123"), Role.AUDITOR));
            UserAccount seller = users.save(new UserAccount("20230001", "小林", "林同学", "计算机学院", encoder.encode("demo123"), Role.STUDENT));
            UserAccount buyer = users.save(new UserAccount("20230002", "小周", "周同学", "经管学院", encoder.encode("demo123"), Role.STUDENT));
            Item i = new Item();
            i.setSellerId(seller.getId());
            i.setCategoryId(books.getId());
            i.setTitle("高等数学教材");
            i.setDescription("九成新，适合大一课程");
            i.setPrice(new BigDecimal("25.00"));
            i.setItemCondition(ItemCondition.LIKE_NEW);
            i.setDeliveryMethod(DeliveryMethod.IN_PERSON);
            i.setStatus(ItemStatus.LISTED);
            items.save(i);
        };
    }
}