package cn.metro2.toilet;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Connection;

/** 启动上下文与数据库连通性检查。没有可用测试库时跳过，不算失败。 */
@ActiveProfiles("test")
@SpringBootTest
class BasicContextIT {
    @Autowired
    private javax.sql.DataSource dataSource;

    @Test
    void contextLoads() {
        Assumptions.assumeTrue(databaseAvailable(), "未配置可访问的 MySQL 测试库，跳过上下文启动检查");
    }

    private boolean databaseAvailable() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(3);
        } catch (Exception exception) {
            return false;
        }
    }
}
