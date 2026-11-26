package com.campus.trade.config;

import com.campus.trade.domain.*;
import com.campus.trade.identity.PrivateFields;
import com.campus.trade.repo.*;
import java.math.BigDecimal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;

/** demo 环境首次启动时创建演示账号、分类和一件已上架商品。 */
@Configuration
@Profile("demo")
public class DemoDataConfig {

    @Bean
    CommandLineRunner seed(
        UserRepository users,
        CategoryRepository categories,
        ItemRepository items,
        PasswordEncoder encoder,
        PrivateFields fields,
        TransactionTemplate transaction
    ) {
        return args -> transaction.executeWithoutResult(status -> {
            if (users.count() > 0) {
                ensureSecondAdmin(users, encoder, fields);
                return;
            }
            Category books = categories.findById("cat-textbook").orElseThrow();
            saveVerified(users,
                new UserAccount(
                    "90000001",
                    "平台管理员",
                    "管理员",
                    "学生处",
                    encoder.encode("admin123"),
                    Role.ADMIN
                )
            );
            saveVerified(users,
                new UserAccount(
                    "90000002",
                    "审核员",
                    "审核员",
                    "学生处",
                    encoder.encode("audit123"),
                    Role.AUDITOR
                )
            );
            UserAccount seller = saveVerified(users,
                new UserAccount(
                    "20230001",
                    "小林",
                    "林同学",
                    "计算机学院",
                    encoder.encode("demo123"),
                    Role.STUDENT
                )
            );
            saveVerified(users,
                new UserAccount(
                    "20230002",
                    "小周",
                    "周同学",
                    "经管学院",
                    encoder.encode("demo123"),
                    Role.STUDENT
                )
            );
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
            ensureSecondAdmin(users, encoder, fields);
        });
    }

    /**
     * 演示环境保证存在第二位管理员：申诉复核要求复核人不得为原处置执行人， 只有一位管理员时无法走完改判流程。
     */
    private void ensureSecondAdmin(
            UserRepository users, PasswordEncoder encoder, PrivateFields fields) {
        // 学号列以密文索引存储，存在性判断必须用同一套索引函数，否则重复启动会撞唯一约束。
        if (users.findByStudentIndex(fields.index("90000003")).isPresent()) {
            return;
        }
        saveVerified(users,
            new UserAccount(
                "90000003",
                "复核管理员",
                "复核员",
                "学生处",
                encoder.encode("admin123"),
                Role.ADMIN
            )
        );
    }
    private UserAccount saveVerified(UserRepository users, UserAccount user) {
        user.markDemoVerified();
        return users.save(user);
    }
}
