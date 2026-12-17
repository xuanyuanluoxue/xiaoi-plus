/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.test;

/**
 * 桌面测试入口：javac + java 直接跑，不依赖任何测试框架。
 *
 * <p>注意：版本映射与改写策略已迁移到 Rust（`rust/xiaoi-core`），
 * 由 `cargo test` 覆盖。这里只保留仍在 Java 侧的纯 JVM 逻辑。</p>
 */
public final class TestMain {

    private TestMain() {}

    public static void main(String[] args) {
        System.out.println("==> xiaoi-sdk 纯 JVM 层单元测试");
        int failed = 0;

        failed += run("ContractTest", ContractTest::run);
        failed += run("ConfigPortTest", ConfigPortTest::run);
        failed += run("BridgeTest", BridgeTest::run);
        failed += run("ConfigStoreTest", () -> {
            try {
                return ConfigStoreTest.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        failed += run("RecordStoreTest", () -> {
            try {
                return RecordStoreTest.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        failed += run("MemoryDocTest", MemoryDocTest::run);
        failed += run("UsageTest", UsageTest::run);
        failed += run("SdkClientTest", () -> {
            try {
                return SdkClientTest.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        System.out.println();
        if (failed == 0) {
            System.out.println("==> 全部通过");
        } else {
            System.out.println("==> 失败断言总数：" + failed);
            throw new AssertionError("失败断言数：" + failed);
        }
    }

    private interface Suite {
        int run() throws Exception;
    }

    private static int run(String name, Suite suite) {
        try {
            return suite.run();
        } catch (Throwable t) {
            System.out.println("  FAIL " + name + " 套件异常: " + t);
            return 1;
        }
    }
}
