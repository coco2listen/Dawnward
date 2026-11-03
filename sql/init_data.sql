-- ============================================================
-- 初始化数据脚本（Dawnward）
-- 不包含 user 表数据，其余表均插入种子数据
-- 所有时间戳使用固定的"上线日"：2026-06-20
-- create_user_id = 1 视为默认管理员
-- ============================================================

USE dawnward;


-- ============================================================
-- 1. 题库表 question_bank
-- ============================================================
INSERT INTO question_bank (id, title, picture, create_user_id, description, question_count, create_time, edit_time, update_time, deleted)
VALUES (10001, 'Java 基础',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/java-basic.png',
        1,
        '涵盖 Java 语言核心知识点：面向对象、集合框架、JVM、并发编程、异常机制等。适用于 Java 后端岗位面试准备。',
        7, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10002, 'Spring 框架',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/spring.png',
        1,
        'Spring / Spring Boot / Spring Cloud 框架面试题，涵盖 IoC、AOP、自动配置、事务管理、微服务等。',
        2, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10003, '数据结构与算法',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/algorithm.png',
        1,
        '常见面试算法题与数据结构：数组、链表、树、图、动态规划、排序、LRU 缓存等。',
        2, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10004, '数据库',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/database.png',
        1,
        '关系型数据库（MySQL）与 NoSQL（Redis）面试题：索引、事务、锁、持久化、集群等。',
        2, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10005, '系统设计',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/system-design.png',
        1,
        '高并发、分布式、微服务架构等系统设计题，考察架构思维与工程落地能力。',
        1, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10006, '计算机网络',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/network.png',
        1,
        'HTTP/HTTPS、TCP/IP、DNS、WebSocket 等网络协议面试题，侧重高频考点。',
        2, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0),
       (10007, '操作系统',
        'https://cdn.jsdelivr.net/gh/coco8talk/interview-assets@main/bank/os.png',
        1,
        '进程与线程管理、内存管理、IO 模型等操作系统核心概念，覆盖后端面试高频题。',
        2, '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0);


-- ============================================================
-- 2. 题目表 question
-- ============================================================
INSERT INTO question (id, title, content, answer, create_user_id, tags, difficulty, view_num, thumb_num, favour_num, need_vip, review_status, create_time, edit_time, update_time, deleted, version)
VALUES
-- Java 基础题库（id: 20001~20007）
(20001, 'Java 中 HashMap 的底层实现原理是什么？',
 '请详细说明 Java 8 中 HashMap 的数据结构、put 和 get 的流程、扩容机制，以及为什么线程不安全。',
 '### HashMap 底层结构（Java 8+）\n\n1. **数据结构**：数组 + 链表 + 红黑树。数组的每个位置称为 bucket，当链表长度 ≥ 8 且数组长度 ≥ 64 时，链表转为红黑树。\n\n2. **put 流程**：\n   - 计算 key 的 hashCode()，再通过扰动函数 `(h = key.hashCode()) ^ (h >>> 16)` 取到 hash 值。\n   - `(n - 1) & hash` 定位 bucket 下标。\n   - 若 bucket 为空则直接插入；否则遍历链表/红黑树：\n     - 存在相同 key → 覆盖 value。\n     - 不存在 → 尾插法插入（Java 8 改用尾插解决死循环问题）。\n   - 插入后检查 size > threshold（容量 × 0.75）→ 扩容。\n\n3. **get 流程**：\n   - 同 put 定位 bucket。\n   - bucket 头结点命中则返回；否则遍历链表/红黑树，通过 equals() 比较 key。\n\n4. **扩容机制**：\n   - 默认容量 16，负载因子 0.75，每次扩容为 2n。\n   - 扩容时元素重新 hash：因容量为 2 的幂，元素要么在原位置，要么在原位置 + oldCap。\n\n5. **线程不安全**：\n   - Java 7：扩容时头插法导致环形链表死循环。\n   - Java 8：尾插避免了死循环，但 put 时可能发生数据覆盖（多线程同时 put 导致 size 不一致等）。\n   - **替代方案**：多线程环境建议使用 ConcurrentHashMap 或 Collections.synchronizedMap()。',
 1, '["后端","Java","集合","HashMap"]', 2, 1280, 85, 60, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20002, '谈谈 Java 内存区域（运行时数据区）',
 '请说明 JVM 运行时数据区分为哪几个部分，各区域的作用是什么？哪些是线程私有的，哪些是共享的？',
 '### JVM 运行时数据区\n\n#### 线程私有区域\n1. **程序计数器（Program Counter Register）**：\n   - 记录当前线程执行的字节码行号。\n   - 唯一不存在 OOM 的区域。\n\n2. **Java 虚拟机栈（Java Virtual Machine Stack）**：\n   - 每个方法执行时创建一个栈帧，存储局部变量表、操作数栈、动态链接、方法出口。\n   - 递归过深 → StackOverflowError；线程太多 → OOM。\n\n3. **本地方法栈（Native Method Stack）**：\n   - 为 native 方法服务，结构与虚拟机栈类似。\n\n#### 线程共享区域\n4. **堆（Heap）**：\n   - 存储对象实例与数组，GC 主要回收区域。\n   - 逻辑上分新生代（Eden / S0 / S1）与老年代。\n\n5. **方法区（Method Area）/ 元空间**：\n   - 存储类元信息、常量、静态变量、JIT 编译后代码。\n   - Java 8 以后以 Metaspace（本地内存）替代永久代。',
 1, '["后端","Java","JVM","内存区域"]', 2, 960, 72, 45, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20003, 'Java 中 synchronized 和 ReentrantLock 的区别',
 '请比较 synchronized 关键字与 ReentrantLock 在使用方式、功能特性、性能上的区别。',
 '### synchronized vs ReentrantLock\n\n| 对比维度 | synchronized | ReentrantLock |\n|---------|-------------|---------------|\n| 用法 | 修饰方法或代码块，自动加解锁 | lock() / unlock() 需在 finally 释放 |\n| 灵活性 | 低，无法中断等待、无法超时 | 高，支持 tryLock(timeout) / lockInterruptibly() |\n| 公平性 | 非公平 | 默认非公平，构造传 true 为公平 |\n| 条件变量 | 只有一个等待集（wait/notify） | 可创建多个 Condition，精确唤醒 |\n| 锁状态 | 不可检测 | tryLock() 可检测是否获取到锁 |\n| 实现 | JVM 层面（Monitor） | JDK 层面（AQS） |\n| 性能 | 低竞争时更优（偏向锁/轻量锁） | 高竞争时有更稳定的吞吐 |\n| 底层 | 通过 Monitor.enter / exit + ObjectMonitor | 基于 AbstractQueuedSynchronizer（CAS + CLH 队列） |\n\n**选择建议**：无特殊需求优先用 synchronized，代码更简洁；需要超时、可中断、多条件通知时用 ReentrantLock。',
 1, '["后端","Java","并发","锁"]', 2, 820, 58, 38, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20004, 'Spring Boot 自动配置原理是什么？',
 '请详细说明 @SpringBootApplication 注解的组成以及自动配置的加载流程。',
 '### Spring Boot 自动配置原理\n\n1. **入口注解**：@SpringBootApplication = @SpringBootConfiguration + @EnableAutoConfiguration + @ComponentScan。\n\n2. **核心机制**：@EnableAutoConfiguration 通过 @Import(AutoConfigurationImportSelector.class) 导入配置。\n\n3. **加载流程**：\n   - AutoConfigurationImportSelector 的 selectImports() 方法。\n   - 读取所有 spring-boot-autoconfigure 包下 META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports 文件。\n   - 每一行是一个自动配置类的全限定名。\n   - 逐条检查 @Conditional 系列条件（如 @ConditionalOnClass / @ConditionalOnMissingBean / @ConditionalOnProperty 等）。\n   - 条件匹配的配置类被注入容器。\n\n4. **自定义 starter 关键点**：\n   - 添加 spring.factories 或 AutoConfiguration.imports 注册自动配置类。\n   - 使用 @ConfigurationProperties 绑定配置前缀。\n   - 条件注解控制配置是否生效。',
 1, '["后端","Spring","Spring Boot","自动配置","框架"]', 2, 750, 62, 40, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20005, 'Spring 事务失效的场景有哪些？',
 '请列举 Spring 声明式事务失效的常见场景，并说明原因和解决方案。',
 '### Spring 事务失效常见场景\n\n1. **同类方法自调用**\n   - 原因：@Transactional 走 AOP 代理，同类方法调用不走代理对象，没有拦截器。\n   - 解决：注入自身（循环注入 + @Lazy）或 ApplicationContext.getBean() 获取代理对象。\n\n2. **方法非 public**\n   - 原因：CGLIB / JDK 代理默认只拦截 public 方法（@Transactional 在 protected/private 上不生效）。\n   - 解决：改为 public，或使用 AspectJ 织入。\n\n3. **异常被 try-catch 吞掉**\n   - 原因：事务拦截器未收到异常信号，无法回滚。\n   - 解决：捕获后手动抛出运行时异常，或通过 TransactionAspectSupport.currentTransactionStatus().setRollbackOnly() 标记回滚。\n\n4. **异常类型不对**\n   - 原因：默认只回滚 RuntimeException 和 Error，checked Exception 不回滚。\n   - 解决：指定 @Transactional(rollbackFor = Exception.class)。\n\n5. **传播行为设置不当**\n   - 原因：REQUIRES_NEW 会挂起外层事务；SUPPORTS/NOT_SUPPORTED 不支持回滚。\n\n6. **数据库引擎不支持事务**（如 MySQL MyISAM）。\n\n7. **多线程**：@Transactional 不能跨线程传播 ThreadLocal 中的数据库连接。',
 1, '["后端","Spring","事务","AOP","框架"]', 2, 680, 55, 35, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20006, '反转链表',
 '请实现一个函数：输入一个单链表的头节点，将其反转并输出反转后的头节点。',
 '### 反转链表（迭代法）\n\n```java\npublic ListNode reverseList(ListNode head) {\n    ListNode prev = null;\n    ListNode curr = head;\n    while (curr != null) {\n        ListNode next = curr.next;\n        curr.next = prev;\n        prev = curr;\n        curr = next;\n    }\n    return prev;\n}\n```\n\n**思路**：\n- 用 prev 记录已反转部分头节点，curr 遍历原链表。\n- 每次先暂存 curr.next，将 curr.next 指向 prev，然后 prev/curr 同步后移。\n\n**复杂度**：\n- 时间 O(n)，空间 O(1)。\n\n**递归法**（简写）：\n```java\npublic ListNode reverseList(ListNode head) {\n    if (head == null || head.next == null) return head;\n    ListNode newHead = reverseList(head.next);\n    head.next.next = head;\n    head.next = null;\n    return newHead;\n}\n```',
 1, '["后端","算法","链表","数据结构"]', 1, 1500, 90, 72, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20007, 'LRU 缓存实现',
 '请设计并实现一个 LRU（最近最少使用）缓存，支持 get(key) 和 put(key, value) 操作，时间复杂度均为 O(1)。',
 '### LRU 缓存（哈希表 + 双向链表）\n\n```java\nclass LRUCache {\n    class DLinkedNode {\n        int key, value;\n        DLinkedNode prev, next;\n        DLinkedNode() {}\n        DLinkedNode(int key, int value) { this.key = key; this.value = value; }\n    }\n\n    private Map<Integer, DLinkedNode> cache = new HashMap<>();\n    private int size, capacity;\n    private DLinkedNode head, tail;\n\n    public LRUCache(int capacity) {\n        this.size = 0;\n        this.capacity = capacity;\n        head = new DLinkedNode();\n        tail = new DLinkedNode();\n        head.next = tail;\n        tail.prev = head;\n    }\n\n    public int get(int key) {\n        DLinkedNode node = cache.get(key);\n        if (node == null) return -1;\n        moveToHead(node);\n        return node.value;\n    }\n\n    public void put(int key, int value) {\n        DLinkedNode node = cache.get(key);\n        if (node != null) {\n            node.value = value;\n            moveToHead(node);\n        } else {\n            node = new DLinkedNode(key, value);\n            cache.put(key, node);\n            addToHead(node);\n            if (++size > capacity) {\n                DLinkedNode tail = removeTail();\n                cache.remove(tail.key);\n                size--;\n            }\n        }\n    }\n    private void addToHead(DLinkedNode node) {\n        node.prev = head;\n        node.next = head.next;\n        head.next.prev = node;\n        head.next = node;\n    }\n\n    private void removeNode(DLinkedNode node) {\n        node.prev.next = node.next;\n        node.next.prev = node.prev;\n    }\n\n    private void moveToHead(DLinkedNode node) {\n        removeNode(node);\n        addToHead(node);\n    }\n\n    private DLinkedNode removeTail() {\n        DLinkedNode res = tail.prev;\n        removeNode(res);\n        return res;\n    }\n}\n```\n\n**思路**：\n- 双向链表维护访问顺序，最近访问的节点移到链表头部。\n- HashMap 提供 O(1) 查找，链表节点存储键值对。\n- 容量满时删除尾部节点（最近最少使用）。\n\n**复杂度**：\n- 时间 O(1)，空间 O(capacity)。',
 1, '["后端","算法","LRU","缓存"]', 2, 1100, 78, 55, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20008, 'MySQL 的索引结构为什么用 B+ 树？',
 '请对比 B+ 树与 B 树、红黑树、哈希索引，说明 MySQL InnoDB 选择 B+ 树的理由。',
 '### 为什么 MySQL 选择 B+ 树\n\n1. **B+树 vs B树**\n   - B 树：非叶子节点也存数据，导致每个节点能存的指针更少，树更高，磁盘 IO 更多。\n   - B+树：只有叶子节点存数据，非叶子存指针，扇出更大（页大小 16KB 下可存上千键值），树高约为 2~3 层。\n\n2. **B+树 vs 红黑树**\n   - 红黑树高度 O(log n)，n 大时约 20+ 层，磁盘 IO 次数过多。\n   - B+树利用页预读和扇出优势，磁盘 IO 次数远少于红黑树。\n\n3. **B+树 vs 哈希索引**\n   - 哈希索引适合等值查询（=），不支持范围查询（> < BETWEEN）、排序、模糊匹配。\n   - B+树叶子节点形成有序双向链表，天然支持范围扫描与排序。\n\n4. **B+树的额外优点**\n   - 叶子节点双向链表，范围查询直接顺序扫描。\n   - 聚簇索引：叶子节点存完整行数据，主键查询仅一次 IO 就能拿到整行。',
 1, '["后端","MySQL","索引","B+树","数据库"]', 2, 900, 68, 42, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20009, 'Redis 的持久化机制有哪些？',
 '请说明 RDB 和 AOF 两种持久化方式的原理、优缺点以及适用场景。',
 '### Redis 持久化机制\n\n#### 1. RDB（快照）\n- **原理**：fork 子进程将内存数据写入临时 RDB 文件，写完后原子替换。\n- **触发**：save 同步 / bgsave 异步 / 配置自动（如 `save 900 1`）。\n- **优点**：文件二进制紧凑，恢复快，适合备份/灾难恢复。\n- **缺点**：fork 阻塞主进程（大实例耗时），可能丢数据（两次快照间的写操作）。\n\n#### 2. AOF（Append-Only File）\n- **原理**：将写命令追加到 AOF 文件末尾。\n- **三种刷盘策略**：\n  - always：每命令同步磁盘（最安全，最慢）。\n  - everysec：每秒一次 fsync（推荐，最多丢 1s 数据）。\n  - no：由 OS 决定刷盘。\n- **重写机制**：AOF 文件过大时 bgrewriteaof 合并为最小指令集。\n- **优点**：数据安全更好（everysec 丢 1s）。\n- **缺点**：文件更大，恢复速度比 RDB 慢。\n\n#### 3. 混合持久化（Redis 4.0+）\n- AOF 重写时直接写入当前 RDB 格式的内容，后续增量用 AOF。\n- 兼顾 RDB 的恢复速度和 AOF 的数据安全性。',
 1, '["后端","Redis","持久化","RDB","AOF","缓存"]', 2, 780, 52, 33, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20010, '设计一个短链接生成系统',
 '请设计一个短链接系统，支持生成短链和通过短链访问原链接。要求说明数据存储、唯一 ID 生成、跳转流程等。',
 '### 短链接系统设计\n\n#### 核心流程\n1. **生成短链**：输入长 URL → 生成唯一 ID → Base62 编码（6~7 位短码）→ 存储映射关系 → 返回短链接。\n2. **访问跳转**：请求短链接 → 查映射表获取长 URL → 301/302 重定向。\n\n#### ID 生成方案\n- **发号器**（推荐）：利用数据库自增 ID 或 Snowflake，保证唯一且递增。\n- **哈希+去重**：MD5(sum64) 取前 6~7 位，碰撞时加盐重算。\n\n#### Base62 编码\n- 62 个字符（0-9a-zA-Z），6 位 = 62^6 ≈ 560 亿，足够。\n\n#### 存储设计\n- **关系表**（MySQL）：id | short_code | long_url | created_at | expired_at。\n- **缓存**（Redis）：String 结构，K=短码 → V=长 URL，配合 TTL 减轻 DB 压力。\n\n#### 高可用\n- 读多写少：Redis 缓存 + 本地 Caffeine 二级缓存。\n- 流量削峰：MQ 异步落库写操作。\n- 冷热分离：过期短链归档到冷存。',
 1, '["后端","系统设计","短链","分布式","架构"]', 3, 620, 48, 30, 1, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20011, 'TCP 三次握手和四次挥手的过程',
 '请详细描述 TCP 三次握手建立连接和四次挥手断开连接的过程，包括各状态的变迁。',
 '### TCP 三次握手（建立连接）\n\n```\n1. Client → Server：SYN=1, seq=x           （SYN_SENT）\n2. Server → Client：SYN=1, ACK=1, seq=y, ack=x+1  （SYN_RCVD）\n3. Client → Server：ACK=1, seq=x+1, ack=y+1  （ESTABLISHED）\n```\n\n**为什么是三次而不是两次？**\n- 防止已失效的连接请求被服务端误认为是新的连接请求，从而建立空连接浪费资源。\n- 三次握手让双方都能确认对方和自己的收发能力正常。\n\n### TCP 四次挥手（断开连接）\n\n```\n1. Client → Server：FIN=1, seq=u            （FIN_WAIT_1）\n2. Server → Client：ACK=1, seq=v, ack=u+1   （CLOSE_WAIT，客户端进入 FIN_WAIT_2）\n3. Server → Client：FIN=1, ACK=1, seq=w, ack=u+1  （LAST_ACK）\n4. Client → Server：ACK=1, seq=u+1, ack=w+1  （TIME_WAIT，2MSL 后关闭）\n```\n\n**为什么是四次而不是三次？**\n- 服务端收到 FIN 后可能还有数据未发完，不能立即关闭；先 ACK 确认收包，待数据发完再发 FIN。\n\n**TIME_WAIT 为什么是 2MSL？**\n- 保证最后一个 ACK 能到达对端，若丢失可重传。\n- 让本次连接的所有报文在网络中消失，避免干扰后续相同四元组的连接。',
 1, '["后端","计算机网络","TCP","三次握手","四次挥手"]', 1, 1350, 82, 58, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20012, 'HTTPS 的握手过程是怎样的？',
 '请说明 HTTPS 中 TLS 握手的流程，以及相比 HTTP 多了哪些安全特性。',
 '### HTTPS TLS 握手（1.2，默认 RSA 密钥交换）\n\n```\n1. Client → Server：Client Hello（TLS 版本、密码套件列表、随机数 client_random）\n2. Server → Client：Server Hello（选定的密码套件、随机数 server_random）\n                   + Certificate（服务器数字证书，含公钥）\n                   + Server Hello Done\n3. Client：验证证书 → 生成随机数 pre_master_secret → 用证书公钥加密发送\n4. Client → Server：Client Key Exchange（加密后的 pre_master_secret）\n5. Client：双方各自用 client_random + server_random + pre_master_secret 生成主密钥 session key\n6. Server → Client：Change Cipher Spec + Finished（加密的握手摘要，确认握手无篡改）\n7. Client → Server：Change Cipher Spec + Finished\n```\n\n#### 相比 HTTP 增加的安全特性\n- **身份认证**：数字证书 + CA 链保证服务器身份。\n- **数据加密**：使用对称密钥（会话密钥）加密传输内容。\n- **数据完整性**：MAC 或 AEAD 防止篡改。\n\n#### TLS 1.3 改进\n- 握手从 2-RTT 降到 1-RTT（首次）或 0-RTT（重复连接）。\n- 移除不安全的密码套件（RSA 密钥交换已弃用，改用 (EC)DHE）。',
 1, '["后端","计算机网络","HTTPS","TLS","安全"]', 2, 720, 50, 35, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20013, '进程和线程的区别是什么？',
 '请从资源占用、调度、通信、切换开销等角度说明进程与线程的区别。',
 '### 进程 vs 线程\n\n| 维度 | 进程 | 线程 |\n|------|------|------|\n| 资源 | 拥有独立的地址空间、文件描述符、堆 | 共享进程的地址空间，拥有各自的栈和寄存器 |\n| 通信 | 进程间通信需 IPC（管道、信号、共享内存、Socket 等） | 直接读写共享变量/内存（需同步） |\n| 调度 | 内核调度 | 内核线程由 OS 调度，用户态线程由用户库调度 |\n| 切换开销 | 上下文切换需切换页表/刷新 TLB，开销大 | 上下文切换不切换地址空间，开销小 |\n| 独立性 | 一个进程崩溃不影响其他进程 | 一个线程崩溃可能导致整个进程挂掉 |\n| 创建 | fork() 开销大，需要复制页表 | pthread_create() 开销小 |\n\n**总结**：进程是资源分配的最小单位，线程是 CPU 调度的最小单位。',
 1, '["后端基础","操作系统","进程","线程"]', 1, 1050, 75, 55, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20014, 'select、poll、epoll 的区别',
 '请比较三种 IO 多路复用机制的实现原理、限制和适用场景。',
 '### select / poll / epoll 对比\n\n| 特性 | select | poll | epoll（Linux） |\n|------|--------|------|----------------|\n| 数据结构 | 位掩码 fd_set（3 个） | pollfd 链表 | 红黑树 + 链表（eventpoll） |\n| 最大连接数 | 1024（FD_SETSIZE） | 无限制 | 无限制 |\n| 触发方式 | 水平触发（LT） | 水平触发（LT） | LT + ET（边缘触发） |\n| 监听效率 | O(n) 遍历全部 fd | O(n) 遍历全部 fd | O(1)：只返回就绪的 fd |\n| fd 拷贝 | 每次调用需从用户态拷贝到内核态 | 同上 | epoll_ctl 注册后免拷贝，epoll_wait 只返回就绪列表 |\n\n#### 核心区别\n- **select**：每次调用需重置 fd_set，位图大小固定 1024，大并发下效率低。\n- **poll**：突破了 1024 限制，但仍是 O(n) 遍历。\n- **epoll**（Linux 2.6+）：\n  - epoll_create 创建 epoll 实例。\n  - epoll_ctl 注册/修改/删除 fd（红黑树维护）。\n  - epoll_wait 只返回已就绪的 fd 列表（双链表），避免无效遍历。\n  - 支持边缘触发（ET）：fd 状态变化时只通知一次，配合非阻塞 IO 实现高性能。\n\n**适用场景**：高并发网络服务（如 Nginx、Netty）首选 epoll。',
 1, '["后端","操作系统","IO多路复用","epoll"]', 2, 850, 60, 38, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20015, 'Java 中 volatile 关键字的语义是什么？',
 '请说明 volatile 关键字的作用，以及它如何保证可见性和有序性。它能否保证原子性？',
 '### volatile 关键字\n\n#### 作用\n1. **可见性**：\n   - 写 volatile 变量时，JMM 会强制将线程本地缓存刷新到主内存。\n   - 读 volatile 变量时，JMM 会强制从主内存读取（禁止使用 CPU 缓存）。\n   - 底层通过 lock 前缀指令实现缓存一致性（MESI 协议）。\n\n2. **有序性**：\n   - 禁止指令重排序（JMM Insert Memory Barrier）。\n   - 写 volatile → StoreStore 屏障 + StoreLoad 屏障。\n   - 读 volatile → LoadLoad 屏障 + LoadStore 屏障。\n\n3. **不能保证原子性**：\n   - 比如 `count++` 是三步操作（读→改→写），volatile 只保证读和写各自是原子的，无法阻止复合操作的线程交错。\n   - 需要原子性时用 AtomicInteger 或 synchronized。\n\n#### 典型应用场景\n- DCL 单例模式中修饰 instance 变量。\n- 状态标志位：`boolean running` 控制线程启停。\n- 读写锁模式：读的是 volatile 写的是 synchronized。',
 1, '["后端","Java","并发","volatile"]', 2, 640, 45, 28, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20016, 'ConcurrentHashMap 的实现原理',
 '请说明 Java 8 中 ConcurrentHashMap 相比 Java 7 的改进，以及如何保证线程安全。',
 '### ConcurrentHashMap（Java 8）\n\n#### 相比 Java 7 的改进\n- **Java 7**：分段锁（Segment 继承 ReentrantLock），默认 16 段，每段一个 HashMap。\n  - 缺点：段内并发低、get 需遍历链表。\n- **Java 8**：放弃分段锁，改用 CAS + synchronized（仅锁链表头节点或红黑树根节点）。\n  - 数据结构与 HashMap 一致：数组 + 链表 + 红黑树。\n\n#### 线程安全保证\n1. **初始化**：sizeCtl 通过 CAS 控制只能一个线程初始化。\n2. **put**：\n   - bucket 为空 → CAS 插入（无锁）。\n   - bucket 不为空 → synchronized 锁住头节点后插入。\n   - 链表转树时同样在锁内操作。\n3. **扩容**：多线程协助扩容（transfer，每个线程负责一段区间）。\n4. **size**：使用 CounterCell 数组分散计数，避免单点竞争。\n5. **get**：不加锁（Node 的 val 和 next 用 volatile 保证可见性）。\n\n**性能总结**：细粒度锁 + CAS 无锁操作使 ConcurrentHashMap 在高并发场景下表现优异。',
 1, '["后端","Java","并发","ConcurrentHashMap"]', 3, 710, 55, 32, 1, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20017, 'JVM 垃圾回收算法有哪些？',
 '请说明标记-清除、标记-复制、标记-整理三种算法的原理、优缺点，以及分代收集策略。',
 '### GC 算法\n\n#### 1. 标记-清除（Mark-Sweep）\n- **过程**：标记存活对象 → 清除未标记对象。\n- **优点**：实现简单，不需要移动对象。\n- **缺点**：产生大量内存碎片；标记和清除两轮遍历耗时。\n\n#### 2. 标记-复制（Mark-Copy）\n- **过程**：内存等分为两块，只使用一块，GC 时将存活对象复制到另一块，清空当前块。\n- **优点**：不会碎片化，分配只需要移动指针（bump-the-pointer）。\n- **缺点**：内存利用率只有 50%。\n- **适用**：新生代（对象存活率低，复制代价小）。\n  - 实际实现（如 Parallel / CMS）：Eden:S0:S1 = 8:1:1，只浪费 10%。\n\n#### 3. 标记-整理（Mark-Compact）\n- **过程**：标记存活对象 → 将存活对象向一端滑动 → 清理边界外内存。\n- **优点**：无碎片，内存利用率高。\n- **缺点**：移动对象需要 STW，开销大。\n- **适用**：老年代（对象存活率高，复制代价大）。\n\n#### 分代收集策略\n- **新生代**：标记-复制（对象朝生夕死）。\n- **老年代**：标记-整理 / 标记-清除（对象存活率高）。\n- **G1 / ZGC**：跨代集成的 Region 化收集器。',
 1, '["后端","Java","JVM","GC"]', 2, 590, 42, 25, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1),

(20018, 'Java 线程池参数如何合理配置？',
 '请说明 ThreadPoolExecutor 的核心参数含义，以及根据 CPU 密集型还是 IO 密集型如何配置。',
 '### 线程池参数详解\n\n#### 核心参数\n| 参数 | 含义 |\n|------|------|\n| corePoolSize | 核心线程数，常驻存活 |\n| maximumPoolSize | 最大线程数 |\n| keepAliveTime | 非核心线程空闲存活时间 |\n| workQueue | 阻塞队列（如 LinkedBlockingQueue / SynchronousQueue） |\n| threadFactory | 线程工厂（自定义名称、daemon） |\n| RejectedExecutionHandler | 拒绝策略（Abort / CallerRuns / Discard / DiscardOldest） |\n\n#### 配置策略\n\n**CPU 密集型**\n- 公式：`corePoolSize = CPU 核数 + 1`。\n- 原因：CPU 密集型任务大部分时间在运算，线程数超过 CPU 核数只会增加上下文切换。\n- +1 是为了补偿页缺失等导致的一丝 IO 停顿。\n\n**IO 密集型**\n- 公式：`corePoolSize = CPU 核数 × 2` 或更精确的 `CPU核数 × (1 + 等待时间/计算时间)`。\n- 原因：IO 等待时不占 CPU，可以让更多线程就绪。\n\n#### 队列选择\n- **LinkedBlockingQueue**（无界）：任务堆积多，可能 OOM，适用于任务量可控。\n- **ArrayBlockingQueue**（有界）：限制堆积，配合拒绝策略。\n- **SynchronousQueue**（直接提交）：不排队，没有空闲线程直接创建新线程（到 max 后拒接）。\n\n#### 实际建议\n- 用自定义 ThreadPoolExecutor，禁止用 Executors.newFixedThreadPool（Integer.MAX_VALUE 队列）。\n- 设置有意义的线程名称（threadFactory）。\n- 使用 CallerRunsPolicy 作为默认拒绝策略，避免任务丢掉。',
 1, '["后端","Java","并发","线程池"]', 2, 550, 40, 22, 0, 1,
 '2026-06-20 10:00:00', '2026-06-20 10:00:00', '2026-06-20 10:00:00', 0, 1);


-- ============================================================
-- 3. 题目审核表 question_review（仅已审核的题目保留历史）
-- ============================================================
INSERT INTO question_review (id, question_id, reviewer_id, review_status, review_message, review_time)
VALUES
-- Java 基础（20001~20003, 20015~20018）全部通过
(30001, 20001, 1, 1, '内容完整，示例清晰，通过。',                       '2026-06-20 10:30:00'),
(30002, 20002, 1, 1, '知识点覆盖全面，通过。',                         '2026-06-20 10:30:00'),
(30003, 20003, 1, 1, '对比表格清晰，通过。',                          '2026-06-20 10:30:00'),
(30004, 20015, 1, 1, '原子性问题说明到位，通过。',                      '2026-06-20 10:30:00'),
(30005, 20016, 1, 1, '版本对比有深度，通过。',                         '2026-06-20 10:30:00'),
(30006, 20017, 1, 1, '算法对比明确，通过。',                          '2026-06-20 10:30:00'),
(30007, 20018, 1, 1, '参数说明和配置建议实用，通过。',                   '2026-06-20 10:30:00'),
-- Spring（20004~20005）
(30008, 20004, 1, 1, '流程图可以再配一个，但文字明了，通过。',            '2026-06-20 10:30:00'),
(30009, 20005, 1, 1, '失效场景列举全面，通过。',                       '2026-06-20 10:30:00'),
-- 算法（20006~20007）
(30010, 20006, 1, 1, '代码正确，复杂度分析清楚，通过。',                 '2026-06-20 10:30:00'),
(30011, 20007, 1, 1, '实现完整，通过。',                             '2026-06-20 10:30:00'),
-- 数据库（20008~20009）
(30012, 20008, 1, 1, '对比维度全面，通过。',                          '2026-06-20 10:30:00'),
(30013, 20009, 1, 1, '三种持久化方式都涵盖了，通过。',                  '2026-06-20 10:30:00'),
-- 系统设计（20010）
(30014, 20010, 1, 1, '架构设计合理，通过。但短码长度需根据业务量确认。',   '2026-06-20 10:30:00'),
-- 网络（20011~20012）
(30015, 20011, 1, 1, '状态机说明详细，通过。',                         '2026-06-20 10:30:00'),
(30016, 20012, 1, 1, 'TLS 1.3 更新有说明，通过。',                    '2026-06-20 10:30:00'),
-- OS（20013~20014）
(30017, 20013, 1, 1, '进程线程对比清晰，通过。',                       '2026-06-20 10:30:00'),
(30018, 20014, 1, 1, '三表对比详尽，通过。',                          '2026-06-20 10:30:00');


-- ============================================================
-- 4. 题库-题目关联表 question_bank_question
-- ============================================================
INSERT INTO question_bank_question (id, question_bank_id, question_id, create_user_id, sort_order, create_time, update_time)
VALUES
-- Java 基础（10001）：所有 Java 题目
(40001, 10001, 20001, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40002, 10001, 20002, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40003, 10001, 20003, 1, 3, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40004, 10001, 20015, 1, 4, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40005, 10001, 20016, 1, 5, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40006, 10001, 20017, 1, 6, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40007, 10001, 20018, 1, 7, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- Spring 框架（10002）
(40008, 10002, 20004, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40009, 10002, 20005, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 数据结构与算法（10003）
(40010, 10003, 20006, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40011, 10003, 20007, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 数据库（10004）
(40012, 10004, 20008, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40013, 10004, 20009, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 系统设计（10005）
(40014, 10005, 20010, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 计算机网络（10006）
(40015, 10006, 20011, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40016, 10006, 20012, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 操作系统（10007）
(40017, 10007, 20013, 1, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(40018, 10007, 20014, 1, 2, '2026-06-20 10:00:00', '2026-06-20 10:00:00');


-- ============================================================
-- 5. 用户收藏表 user_favourite（用虚拟用户 ID 1001~1003 模拟）
-- ============================================================
INSERT INTO user_favourite (id, user_id, question_id, create_time)
VALUES
(50001, 1001, 20001, '2026-06-20 12:00:00'),
(50002, 1001, 20006, '2026-06-20 12:05:00'),
(50003, 1001, 20011, '2026-06-20 12:10:00'),
(50004, 1002, 20004, '2026-06-20 13:00:00'),
(50005, 1002, 20008, '2026-06-20 13:05:00'),
(50006, 1002, 20013, '2026-06-20 13:10:00'),
(50007, 1003, 20010, '2026-06-20 14:00:00'),
(50008, 1003, 20016, '2026-06-20 14:05:00');


-- ============================================================
-- 6. 用户点赞表 user_thumb（用虚拟用户 ID 1001~1003 模拟）
-- ============================================================
INSERT INTO user_thumb (id, user_id, question_id, create_time)
VALUES
(60001, 1001, 20001, '2026-06-20 12:01:00'),
(60002, 1001, 20002, '2026-06-20 12:02:00'),
(60003, 1001, 20006, '2026-06-20 12:03:00'),
(60004, 1002, 20004, '2026-06-20 13:01:00'),
(60005, 1002, 20008, '2026-06-20 13:02:00'),
(60006, 1002, 20011, '2026-06-20 13:03:00'),
(60007, 1003, 20010, '2026-06-20 14:01:00'),
(60008, 1003, 20013, '2026-06-20 14:02:00'),
(60009, 1003, 20016, '2026-06-20 14:03:00');


-- ============================================================
-- 7. 会员定价配置表 membership_price（自增主键，不指定 id）
-- ============================================================
INSERT INTO membership_price (level_id, duration_type, duration_value, currency, amount, status, create_time, update_time)
VALUES
-- 基础会员（level_id = 1）
(1, 'MONTH',   1,  'CNY',  29.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(1, 'QUARTER', 3,  'CNY',  79.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(1, 'YEAR',    12, 'CNY', 258.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 高级会员（level_id = 2）
(2, 'MONTH',   1,  'CNY',  69.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(2, 'QUARTER', 3,  'CNY', 179.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(2, 'YEAR',    12, 'CNY', 499.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
-- 企业会员（level_id = 3）
(3, 'MONTH',   1,  'CNY', 199.00,  1, '2026-06-20 10:00:00', '2026-06-20 10:00:00'),
(3, 'YEAR',    12, 'CNY', 1999.00, 1, '2026-06-20 10:00:00', '2026-06-20 10:00:00');


-- ============================================================
-- 8. 会员订单表 membership_order（虚拟用户 ID 1001~1003 模拟）
-- ============================================================
INSERT INTO membership_order (id, user_id, out_order_no, order_no, level_id, duration_type, duration_value, amount, currency, payment_status, payment_method, start_time, end_time, create_time, update_time)
VALUES
(70001, 1001, 'O20260620120001', 'A20260620120001001', 1, 'MONTH',  1, 29.00, 'CNY', 'PAID',    'ALIPAY',
 '2026-06-20 12:00:00', '2026-07-20 12:00:00', '2026-06-20 12:00:00', '2026-06-20 12:00:01'),
(70002, 1002, 'O20260620130001', 'A20260620130001001', 2, 'QUARTER', 3, 179.00, 'CNY', 'PAID',    'ALIPAY',
 '2026-06-20 13:00:00', '2026-09-20 13:00:00', '2026-06-20 13:00:00', '2026-06-20 13:00:02'),
(70003, 1003, 'O20260620140001', 'A20260620140001001', 1, 'YEAR',   12, 258.00, 'CNY', 'PAID',    'WECHAT',
 '2026-06-20 14:00:00', '2027-06-20 14:00:00', '2026-06-20 14:00:00', '2026-06-20 14:00:01'),
(70004, 1001, 'O20260620120002', NULL,                 2, 'MONTH',  1, 69.00,  'CNY', 'PENDING', NULL,
 NULL, NULL, '2026-06-20 14:30:00', '2026-06-20 14:30:00');
