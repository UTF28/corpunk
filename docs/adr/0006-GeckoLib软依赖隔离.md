# ADR-0006：GeckoLib 软依赖隔离纪律

- 状态：已接受
- 日期：2026-12-07

## 背景

用户明确：GeckoLib 是**便利实现**，"如无需则不必前置"。也就是 corpunk 必须在**没有 geckolib jar** 的情况下正常启动、正常玩（原生模型肢体照常渲染与移植）。

`mods.toml` 里 `mandatory=false` 只解决**加载期**：FML 不会因为缺前置拒绝启动。它**不解决类加载期**——只要有任何一个会被急加载的类，其字段/方法签名/类注解里出现 geckolib 类型，JVM 解析该类的常量池时就会 `NoClassDefFoundError`，而且往往在完全不同的地方炸（例如实体首次渲染），排查成本极高。

## 决定

**硬纪律（CI 强制，不是代码风格建议）：**

1. 任何 geckolib 类型**不得**出现在：
   - `core/**` 任何位置（`PurityGateTest` + CI grep `software.bernie.geckolib`）；
   - 任何非 `client/render/geo/` 包的类的**签名**（字段、方法参数、返回类型、泛型实参、`extends`/`implements`）；
   - 任何构造期就会执行的代码路径（`@Mod` 构造函数、事件处理类的 `static` 初始化）。
2. `GeoBackend` 只在 `LimbModelBackend.Factory.create()` 里被 `new`，`Factory` 本身只依赖 `LimbModelBackend` 接口。
3. 探测方式是**反射/字符串**，不是 `instanceof`：`ModList.get().isLoaded("geckolib")`。`instanceof GeckoModel` 会把类型拉进常量池。
4. `build.gradle` 默认只给 **`compileOnly`**，且整体包在 `if (providers.gradleProperty('uses_geckolib')...)` 里；`runtimeOnly` 由独立开关 `geckolib_runtime`（默认 `false`）控制。**这不是风格选择，是实测结论**：`net.minecraftforge.renamer` 只重写第三方 jar 的字节码，不改 `@Inject` 注解串与 `*.refmap.json`，于是 geckolib 的 `TextureManagerMixin` 在 userdev 里 PREINJECT 失败、客户端在 `Minecraft.<init>` 崩溃（证据与三条出路见 `docs/dev/环境搭建.md` §6.3）。真机验证"geckolib 在场"这一侧要等那一节解决。
5. `mods.toml` 的 `[[dependencies.corpunk]] modId="geckolib" mandatory=false versionRange="[4.8,)" ordering="AFTER"`。

```java
// 允许
public interface LimbModelBackend { PartPath partPath(String name); }
public final class Factory {
    public static LimbModelBackend create() {
        return geckolibPresent() ? new GeoBackend() : new VanillaBackend();
    }
}
// 禁止：方法签名里出现 geckolib 类型
public static AbstractGeoAnimatable<?,?> asGeo(EntityModel<?> model) { ... }
```

## 为什么不用 `Optional<Object>` / 包装一层就行

包装本身不是重点，**类加载时机**才是。只要 `GeoBackend.class` 在启动阶段被链接（哪怕没人调用它），它的 `implements GeoAnimatable` 就会触发解析。因此：

- 注册类（`registry/**`）里不放 geckolib 渲染器；渲染器注册走**只在 geckolib 在场时才被反射加载的类**。
- `docs/dev/接口契约.md` 规定 `Corpunk.java` 冻结后 ≤6 行，正是为了防止有人在入口里顺手 `new GeoBackend()`。

## 后果

**正面**

- 无 geckolib 时零风险；有 geckolib 时能直接吃骨骼动画与骨骼盒。
- M2 的"GeckoLib 骨骼盒体素化"不需要改架构：`ShapeProvider` 已经是通用入口，`PartPath` 已经能表达骨骼名。

**负面**

- 多一层接口，读代码的人会觉得"为什么不直接用 GeoItem/GeoEntity"。答案就在本文件。
- 反射加载的注册路径比较隐式，IDE 的"查找用法"看不到。缓解：`GeoBackend` 顶部注释写明"本类仅在 geckolib 在场时被 Factory 反射创建"。
- Citadel 同属动画框架，我们**不接**（用户决定）：它自带 mixin、需要 MixinGradle，且与 geckolib 功能重叠。若将来要接，另开 ADR。
- **"geckolib 在场"这条路径目前 dev 里跑不起来**（见决定 4 与 §6.3）。这条纪律因此暂时只能单向验证：无 jar 侧靠 CI，有 jar 侧要靠生产包实测，或先解 refmap 问题。这不影响 M1 的 D 线——渲染联动走 `RenderLivingEvent` + 原生 `ModelPart`，不依赖 geckolib。

## 验证

- CI 追加 `without-geckolib` 作业：`./gradlew build test -Puses_geckolib=false` 必须绿；M1-B4 之后追加 `runGameTestServer` 同参数。
- `PurityGateTest` 遍历 `src/main/java/dev/utf28/corpunk/core`，命中 `import net.minecraft|net.minecraftforge|software.bernie.geckolib` 即失败。
- 本地手工验收（默认配置，即运行时**无** geckolib）：`./gradlew runClient` 进入世界移植一条手臂，渲染与属性都正常，走 `VanillaBackend`。M0-1 已验到 `runClient` 到主菜单、日志出现 `Enabled Gametest Namespaces: [corpunk]`。
- 带 geckolib 的验收（E1 之后）：`./gradlew runClient -Pgeckolib_runtime=true`，前提是 §6.3 的 mixin 问题已有解法；解法确定后写进本 ADR 的补充说明。
