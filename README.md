# corpunk（尸体改造）

Minecraft **Java 1.20.1** / **Forge 47.4.29** 模组。以尸体为资源的赛博改造玩法。

当前里程碑：**M0**（工程骨架）+ **M1**（肢体识别 / 肢体体积 / 肢体属性 三大系统的可运行纵向闭环，含渲染联动）。

## 快速开始

```bash
# 1) 只读参考源码（不参与构建，已 gitignore）
mkdir -p references && git clone --depth 1 -b 1.20.1-latest \
  https://github.com/w1shadel/Cyberware-Reforged.git references/Cyberware-Reforged

# 2) 指定本会话使用的 JDK（不改系统全局）
source scripts/env.sh        # Windows PowerShell:  . scripts\env.ps1

# 3) 首次构建前供给两份 JDK（本机 github.com 不可达，Gradle 自动供给会失败/挂起）
bash scripts/provision-jdk17.sh
bash scripts/provision-jdk8.sh     # 投喂 FG 的 Disco 缓存；映射生成后再跑一次即注册给 Gradle

# 4) 构建 + 单测 + 起客户端
./gradlew build test
./gradlew runClient
```

要求：Gradle 用仓库自带的 wrapper（**9.8.2**，勿用系统 Gradle）；编译目标由 `java.toolchain.languageVersion = 17` 决定，守护进程可跑在 JDK 17 或 25 上。
两份 JDK 的来龙去脉见 [docs/dev/环境搭建.md](docs/dev/环境搭建.md) §6.1 / §6.2 —— 症状（一个抛异常、一个静默挂起、一个伪装成配置缓存序列化错误）都和"缺 JDK"毫无关系。

## 该读哪些文档

| 文档 | 内容 |
|---|---|
| [docs/dev/环境搭建.md](docs/dev/环境搭建.md) | JDK / wrapper / IDE / 常见故障 |
| [docs/dev/接口契约.md](docs/dev/接口契约.md) | `core/**` 契约、1.20.1 API 校正表、并行边界 |
| [docs/dev/数据格式.md](docs/dev/数据格式.md) | anatomy / limb_shape JSON、NBT、线上格式 |
| [docs/dev/体积与渲染.md](docs/dev/体积与渲染.md) | 体素粒度、烘焙管线、渲染即体积 |
| [docs/design/玩法总纲.md](docs/design/玩法总纲.md) | 玩法边界、与 Cyberware 的差异化 |
| [docs/test/测试规范.md](docs/test/测试规范.md) | 四层探针（javac → 离线单测 → Gradle 单测 → 游戏内）、确定性与性能断言、人工验收清单 |
| [docs/adr/](docs/adr/) | 六个不可逆决定（工具链、粒度、尸体存储、形状数据流、卸载精确性、GeckoLib 纪律） |

## 构建脚本注意

本工程是 **ForgeGradle 7**（47.4.29 官方 MDK 自带）。网上绝大多数 1.20.1 教程是 **FG6**：
`minecraft 'net.minecraftforge:forge:...'`、`implementation fg.deobf(...)`、`org.parchmentmc.librarian` 插件——
**这些在本工程里都会失败**。对照表见 [docs/adr/0001-工具链.md](docs/adr/0001-工具链.md)，CI 里有 grep 守卫。

还有一条 FG7 独有的坑：`renamer.dependency(...)` 只重写字节码，**不改第三方 jar 的 mixin 注解串与 refmap**，
所以带 mixin 的模组（含 geckolib）不能进 `runClient` 的运行时——geckolib 默认只是 `compileOnly`。
证据与出路见 [docs/dev/环境搭建.md](docs/dev/环境搭建.md) §6.3、[docs/adr/0006-GeckoLib软依赖隔离.md](docs/adr/0006-GeckoLib软依赖隔离.md)。

## 参考工程许可证

| 工程 | 许可证 | 允许 |
|---|---|---|
| `w1shadel/Cyberware-Reforged` | MIT | 读源码、移植（保留出处注释） |
| `Flaxbeard/Cyberware` | MIT | 同上 |
| `DogGirl/MinecraftCyberwareVisibleModifications` | CC-BY-NC-SA-4.0 | **只读思路，禁止粘代码** |
| Redline Cyberware | PolyForm Shield | **只读思路，禁止粘代码** |

`references/` 目录已 gitignore 且不参与构建。本项目自身许可证待定（`mod_license=All Rights Reserved`）。
