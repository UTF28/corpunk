## What

<!-- 一句话说明这个 PR 改了什么，以及为什么要改。 -->

## Track

- [ ] A 体积内核 / 背包 / 切片 GUI
- [ ] B 解剖识别 / 数据管线 / 形状烘焙 / datagen
- [ ] C 属性 / 尸体 / 网络 / 命令
- [ ] D 渲染联动 / 体素网格化
- [ ] 契约改动（`core/**`，需要两人批准）

## Self-check

- [ ] 没有照抄 FG6 / 1.20.4+ / NeoForge 写法（`fg.deobf`、`IEntityWithComplexSpawn`、`wasDeath()`、`PayloadRegistrar`、data components）
- [ ] `core/**` 里没有 `import net.minecraft`
- [ ] 没有把 `references/` 里的代码粘进 `src/`（仅 `Cyberware-Reforged` 是 MIT 可移植，且必须留出处注释；CC-BY-NC-SA / PolyForm Shield 的工程只允许参考思路）
- [ ] 改了数据/NBT 格式 -> 同步更新 `docs/dev/数据格式.md` 与对应 ADR，并递增 `V:`
- [ ] 改了 `ContainerData` 索引表 -> 同步 `VolumeDataSlots` 注释
- [ ] 新增注册项 -> 走 `registry/` 的 `DeferredRegister`，没有塞进 `Corpunk.java`
- [ ] `./gradlew build test` 本地通过

## Evidence

<!-- 进游戏截图 / 日志片段 / `./gradlew test` 输出。M1 每个任务都规定了可观察的验收证据。 -->
