# 后端开发

Java 17、Spring Boot 3.3.5、Spring Data JPA。开发与部署使用 PostgreSQL，MinIO 提供私有商品图片存储。启动时 Flyway 应用 V1 起的增量 SQL，随后 Hibernate 校验映射。数据库口令、JWT 签名密钥、身份加密密钥与对象存储凭据均从环境注入。

在项目根目录运行以下命令启动本地服务，再运行 API

~~~powershell
. ./scripts/start-services.ps1
cd backend
mvn spring-boot:run '-Dspring-boot.run.profiles=demo'
~~~

API 默认监听 8081。prod 使用外部身份适配器，demo 使用教学账号。数据库连接参数、本机数据与密钥位置、IDEA 启动配置和容器部署步骤见项目根 README.md。

测试执行 `mvn test '-DforkCount=0'`。H2 与其凭据位于测试作用域，生产 JAR 仅包含 PostgreSQL JDBC 驱动。
