# 餐厅经营模组（dining_district）制作计划

目标：Minecraft 1.20.1 / Forge 47.4.0 / Java 17 / official mappings。
模组 ID：`dining_district`；根包：`cn.blockforge.generated.diningdistrict`。

---

## 一、设计确认

### 1. 整体架构
- **服务端权威**：所有状态（餐厅、声望、队列、订单、钱货）只在服务端读写；客户端只负责渲染与发请求包。
- **客户端/服务端分离**：`Screen`、`EntityRenderDispatcher` 预览等全部放在 `client` 子包，并用 `Dist.CLIENT` 标注，服务端不加载。
- **不硬编码原版生物**：实体候选一律遍历 `BuiltInRegistries.ENTITY_TYPE`；刷新顾客时只按 `ResourceLocation` 查表再 `EntityType.create(level)`，任何模组生物都能用。
- **不要求自定义实体类**：顾客就是"被打了状态标签的普通生物"，状态写进实体的 `PersistentData`（跟随存档的实体附加数据），由服务端 Tick 事件推进状态机。不需要注册任何实体。
- **注册方式**：全部用 `DeferredRegister` + `RegistryObject`（物品、方块、方块实体、菜单、创造栏）。
- **存储**：`SavedData`（餐厅全局数据）+ `BlockEntity` NBT（收银机）+ `ItemStack` NBT（白名单/菜单）+ 实体 `PersistentData`（顾客）。

### 2. 世界规则（保守假设，实现时在注释里列出）
| 项目 | 假设 |
|---|---|
| 经营权范围 | 屋顶方块集合的 XZ 投影 → AABB 平面；Y 方向从屋顶最低处向下 `territoryHeight`（默认 6 格）到屋顶最高处。 |
| 屋顶扫描 | 从玩家位置向上找第一层"屋顶面"（该方块是完整方块/半砖/台阶且下方可通行），再做 6 向 BFS 只连完整方块、半砖、台阶；连通数默认 ≥15 成功；上限 2048 防爆。 |
| 门 | 用执照 Shift 右键方块设置/取消，最多 2 个；门必须是经营范围内方块。门是顾客刷新点。 |
| 白名单如何进到餐厅 | 白名单道具本身带 NBT 列表；**手持白名单右键门 → 把列表抄进该门所属餐厅**（提示"已绑定 N 种生物"）；否则右键打开勾选 GUI。收银机优先级最高（右键收银机 = 打开矿物设置 GUI）。 |
| 收银机绑定餐厅 | 放置/右键/定时检查：在经营范围 AABB 内的餐厅里，选离收银机最近的；写进 BE 的 `Restaurant` 字段。多个收银机共享同一 `RestaurantData` 的声望。 |
| 排队 | 收银机按放置朝向的"正前方"排直线，第 i 位 = 收银机前 (i+1)×`queueSpacing` 格；该位置不能站则向左右两侧交替偏移。走位优先用生物自己的 `PathNavigation`，无法寻路（非 `Mob`）时退回"直接挪过去"。 |
| 订单生成 | 队首顾客到达且收银机未阻塞时，从餐厅已绑定菜单里随机挑 1~3 道启用中的菜，每道数量 1~2，写成订单票；玩家右键队首确认后才算下单。 |
| 座位 | 经营范围 AABB 内的**台阶 / 半砖**，且上方为空气。坐下 = 占用写进 `RestaurantData`，生物站在座位上（`Mob#setPose(SITTING)` 能设就设）。找不到座位 → 原地等 + 置收银机 `Blocked` 标志阻塞新点单。 |
| 头顶文字 | 用实体 `CustomName` + `setCustomNameVisible(true)`（不写渲染覆盖，最稳）；每 10 tick 刷一次"缺 N 份 / 剩余 X 秒"。 |
| 报酬换算 | 订单总价 T = Σ 售价×数量 → 从收银机可接受矿物里按"矿物价值表"从高价到低价贪心换算成物品，至少给 1 个；收银机物品栏塞不下就掉在收银机旁。收银机没配任何矿物 → 用配置里的兜底矿物（默认绿宝石）。 |
| 声望公式 | 完成：`+基础奖励 + Σ(售价-基础价值)×系数`（差值为正扣、为负加，取整）；失败：`-失败扣减`；最终夹在 `[repMin, repMax]`。调价本身不动声望。 |
| 维度 | 每个维度独立存自己的 `SavedData`（坐标按该维度世界坐标）；不做跨维度餐厅。 |
| 存档恢复 | 顾客状态全在 `PersistentData`，重载后 Tick 处理器按状态续跑；BE 里队列存 UUID，失效 UUID 自动清理。 |

### 3. 有意不做/后置
- 菜单编辑器先做"点击背包里可食用物品加入"，再在屏幕层补"框选多格拖入"（不做原版 Slot 拖拽，避免物品被真的拖走）。
- 顾客寻路失败时保留"直接挪动"兜底（模组生物无 AI 时不至于卡死）。
- 不做跨维度、不做多人同时编辑同一菜单的冲突合并。

---

## 二、文件/类清单

```
cn.blockforge.generated.diningdistrict
├── DiningDistrictMod.java          // @Mod 入口：注册总线、事件、配置、网络、命令
├── registry/
│   ├── ModItems.java               // whitelist / license / menu / cashier(BlockItem)
│   ├── ModBlocks.java              // cashier 方块
│   ├── ModBlockEntities.java       // cashier BlockEntityType
│   ├── ModMenus.java               // CASHIER 容器菜单类型
│   ├── ModConfig.java              // ForgeConfigSpec 全部可调项
│   └── ModCreativeTab.java         // BuildCreativeModeTabContentsEvent 加入原版食物/工具栏
├── item/
│   ├── WhitelistItem.java          // 右键：收银机>门>打开勾选GUI；NBT 读写 allowedEntityIds
│   ├── LicenseItem.java            // 右键扫描屋顶开店；Shift右键设/取消门
│   └── MenuItem.java               // 右键打开菜单编辑GUI；右键收银机绑定菜单到餐厅
├── block/
│   ├── CashierBlock.java           // BaseEntityBlock + 朝向 + 右键分流（空手开容器 / 持白名单开设置）
│   └── CashierBlockEntity.java     // 物品栏、矿物白名单、绑定餐厅、队列、阻塞标志、NBT
├── data/
│   ├── WhitelistData.java          // ItemStack NBT: allowedEntityIds 读写
│   ├── MenuData.java               // ItemStack NBT: MenuEntry 列表读写（Food/Base/Price/Enabled）
│   ├── MenuEntry.java              // 菜单条目值对象
│   ├── RestaurantData.java         // 单个餐厅：UUID/主人/屋顶/门/范围/声望/菜单/名单/收银机/座位
│   ├── RestaurantManager.java      // SavedData：按维度存 Map<UUID,RestaurantData>
│   ├── OrderData.java              // 订单：OrderItem(Food/Price/Base/Need/Delivered) 列表
│   ├── OrderItem.java
│   ├── CustomerState.java          // 8 态枚举
│   ├── CustomerData.java           // 实体 PersistentData 读写与初始化
│   └── CashierData.java            // 收银机可视数据（声望/绑定/队列数/阻塞）ContainerData 实现
├── logic/
│   ├── RoofScanner.java            // 向上找屋顶 + BFS + AABB
│   ├── RestaurantBinder.java       // 收银机自动绑定、最近收银机/餐厅查找、队列站位计算
│   ├── CustomerManager.java        // Tick 状态机、门刷新、排队、点单、座位、提交、进食、结算
│   ├── SeatManager.java            // 空闲座位查找/占用/释放
│   └── PayoutCalculator.java       // 售价→矿物报酬换算
├── network/
│   ├── ModNetwork.java             // SimpleChannel 注册 + 版本校验
│   ├── C2SToggleWhitelistPacket.java
│   ├── S2CWhitelistSyncPacket.java
│   ├── C2SMenuEditPacket.java      // ADD_SLOT / REMOVE / SET_PRICE / TOGGLE
│   ├── S2CMenuSyncPacket.java
│   ├── C2SCashierSettingsPacket.java // ADD_TAG / ADD_ITEM / REMOVE_TAG / REMOVE_ITEM
│   ├── S2CCashierSettingsSyncPacket.java
│   ├── C2SConfirmOrderPacket.java
│   └── S2COpenScreenPacket.java    // 让客户端打开对应界面（白名单/菜单/收银机设置/顾客点单）
├── client/
│   ├── ClientEvents.java           // MenuScreens.register + 快捷键/右键钩子
│   ├── render/EntityPreviewRenderer.java // EntityRenderDispatcher 旋转渲染预览
│   └── screen/
│       ├── WhitelistScreen.java    // 全实体列表 + 勾选 + 预览/图标回退
│       ├── MenuEditorScreen.java   // 菜单条目 + 调价 + 开关 + 从背包加入
│       ├── CashierSettingsScreen.java // 矿物标签/物品列表编辑
│       ├── CustomerOrderScreen.java   // 队首需求单 + 确定按钮
│       └── CashierScreen.java      // 收银机容器界面（含声望显示）
├── menu/CashierMenu.java           // AbstractContainerMenu + ContainerData
├── command/RestaurantCommands.java // /restaurant info|show|rep|clearqueue|spawn|list
└── event/
    ├── CommonEvents.java           // ServerTickEvent（驱动 CustomerManager）
    └── (右键交互都在 Item/Block 的 use() 里)
```

资源：
```
data/dining_district/recipes/  whitelist.json license.json menu.json cashier.json
assets/dining_district/lang/zh_cn.json en_us.json
assets/dining_district/models/item/*.json + block/cashier.json + blockstates/cashier.json
assets/dining_district/textures/{item,block}/*.png
```

---

## 三、数据模型

### 1. 白名单道具 NBT（ItemStack）
```snbt
{ AllowedEntityIds: ["minecraft:pig", "modid:goblin"] }   // 字符串列表，存 ResourceLocation
```

### 2. 菜单道具 NBT（ItemStack）
```snbt
{ Entries: [ { Food: "minecraft:cooked_beef", Base: 8, Price: 12, Enabled: 1b } ] }
```
`Base` 取 `FoodProperties#getNutrition()`（饱食度）；`Price` 默认 = Base，可改。

### 3. 收银机 BlockEntity NBT
```snbt
{ Items: [...], AcceptTags: ["forge:ores"], AcceptItems: ["minecraft:emerald"],
  Restaurant: "<uuid>", Queue: ["<entityUuid>", ...], Blocked: 0b }
```

### 4. RestaurantData（SavedData `dining_district_restaurants`）
```snbt
{ Restaurants: { "<uuid>": {
    Owner: "<uuid>", Reputation: 20,
    Roof: [[x,y,z], ...], Doors: [[x,y,z], ...],
    Min: [x,y,z], Max: [x,y,z],
    Menu: [ { Food, Base, Price, Enabled } ],
    Allowed: ["minecraft:pig", ...],
    Cashiers: [[x,y,z], ...],
    Seats: [ { Pos: [x,y,z], User: "<customerUuid>" } ],
    Customers: ["<uuid>", ...],
    SpawnCooldown: 0 } } }
```

### 5. 顾客 PersistenceData（key `dining_district:customer`）
```snbt
{ State: "WAIT_FOOD", Restaurant: "<uuid>", Cashier: [x,y,z], Seat: [x,y,z],
  Order: [ { Food, Price, Base, Need, Delivered } ], OrderFile: "<uuid>",
  WaitTicks: 342, EatTicks: 0, QueueIndex: 0 }
```
状态枚举：`APPROACH_CASHIER, QUEUE, ORDERING, FIND_SEAT, WAIT_FOOD, EATING, LEAVING_HAPPY, LEAVING_ANGRY`。

### 6. 配置项（ForgeConfigSpec，server）
`roofMinBlocks=15, roofMaxBlocks=2048, roofScanHeight=16, territoryHeight=6, queueSpacing=1.0,
waitTicks=600, eatTicks=100, repMin=0, repMax=100, repInitial=20, repCompleteBase=5,
priceRepFactor=0.2, repFailPenalty=8, spawnIntervalTicks=100, spawnChanceMin=0.1,
spawnChanceMax=0.8, maxSpawnsPerCycle=2, maxCustomers=8, orderMinDishes=1, orderMaxDishes=3,
mineralValues=["minecraft:emerald=10","minecraft:gold_ingot=4","minecraft:iron_ingot=1"],
fallbackMineral="minecraft:emerald"`

---

## 四、网络包清单（SimpleChannel `dining_district:main`）

| # | 方向 | 包 | 字段 | 服务端校验 |
|---|---|---|---|---|
| 1 | C2S | ToggleWhitelistPacket | hand, entityId(RL), allowed | 实体类型必须在 `BuiltInRegistries.ENTITY_TYPE` 里；改手上物品 NBT，回发 #2 |
| 2 | S2C | WhitelistSyncPacket | list(RL) | 刷客户端 GUI |
| 3 | C2S | MenuEditPacket | hand, action, slot / entityId / price / enabled | 槽位物品必须有 `FoodProperties`；价格夹在 0~9999；改手上菜单 NBT，回发 #4 |
| 4 | S2C | MenuSyncPacket | entries | 刷菜单 GUI |
| 5 | C2S | CashierSettingsPacket | pos, action(TAG/ITEM 增删), id(RL) | pos 处必须是收银机且玩家在 8 格内；物品必须在注册表、标签必须真实存在；回发 #6 |
| 6 | S2C | CashierSettingsSyncPacket | pos, tags, items | 刷设置 GUI |
| 7 | C2S | ConfirmOrderPacket | entityId | 该实体必须是顾客、处于 ORDERING、是该队列队首、玩家 6 格内 → 生成订单票并进入 FIND_SEAT |
| 8 | S2C | OpenScreenPacket | type, pos/entityId | 由服务端交互结果触发，客户端据此开界面 |

不含客户端可信逻辑：客户端所有"勾选/调价/加矿物"都只是请求，结果以服务端回包为准。

---

## 五、阶段实现计划（阶段 0~8，每阶段可编译）

### 阶段 0：工程骨架
- 内容：入口类改名/补注册总线、`ModItems/ModBlocks/ModBlockEntities/ModMenus/ModConfig`、4 个物品 + 收银机方块（占位贴图与模型）、配方 JSON、语言文件、创造栏事件、空网络通道 `ModNetwork`。
- 验收：`mc_build` 通过；进游戏 `/give` 能拿到 4 个物品，收银机能放下。

### 阶段 1：数据模型与网络协议
- 内容：`data/` 全部类（WhitelistData、MenuData/MenuEntry、OrderData/OrderItem、CustomerState、CustomerData、RestaurantData、RestaurantManager(SavedData)、CashierData）、8 个包的定义与注册（处理器先做最小校验/日志）。
- 验收：编译通过；`/restaurant info` 打出 0 个餐厅；白名单/菜单 NBT 读写有单元命令验证。

### 阶段 2：白名单道具与勾选 GUI
- 内容：`WhitelistItem`、`WhitelistScreen`（遍历 `BuiltInRegistries.ENTITY_TYPE` 全量列表、显示 ID/名称、左键勾选）、`EntityPreviewRenderer`（`EntityRenderDispatcher` 旋转渲染 + 失败回退到刷怪蛋/文字图标）、#1/#2/#8 包。
- 验收：手持右键开列表（含模组生物），勾选；退出重进勾选仍在；预览不崩（异常类型自动回退）。

### 阶段 3：营业执照与餐厅管理
- 内容：`LicenseItem`、`RoofScanner`、门设置/取消（≤2，门外提示）、`RestaurantManager` 增删、`/restaurant show` 显示范围、粒子/坐标可视化。
- 验收：屋顶不足 15 提示失败并给数量；成功聊天提示餐厅 UUID 与范围；第 3 个门被拒；右键同一门取消；`/restaurant show` 能看到 AABB。

### 阶段 4：收银机
- 内容：`CashierBlockEntity`（容器实现齐全 + `ContainerHelper` 存取 NBT、矿物标签/物品列表、绑定餐厅、队列、阻塞）、`CashierMenu` + `CashierScreen`（声望显示 4 个 ContainerData）、`RestaurantBinder` 自动绑定最近餐厅、`CashierSettingsScreen`（#5/#6）、ItemTags 支持。
- 验收：空手右键开容器存取物品并看到声望；手持白名单右键开设置界面而不是生物列表；加 `forge:ores` 保存后重启仍在；放在范围内自动绑定、范围外提示未绑定。

### 阶段 5：菜单
- 内容：`MenuItem` + `MenuData`、`MenuEditorScreen`（列出条目、调价、启用开关、点击/框选背包可食用物加入）、右键收银机把菜单绑定进 `RestaurantData.Menu`、未绑定菜单时收银机拒绝点单并提示。
- 验收：合成菜单、加菜、改价保存；手持菜单右键收银机 → 提示"已同步 N 道菜"；没绑定菜单时顾客到队首只提示不给点单。

### 阶段 6：顾客生成与排队
- 内容：`CommonEvents` 的 `ServerTickEvent`、`CustomerManager` 前半（按声望概率从门刷新白名单生物、`maxCustomers` 上限、进范围找最近收银机、队列站位与 `PathNavigation` 走位、APPROACH_CASHIER→QUEUE→ORDERING）、`CustomerOrderScreen`（#7 确认）、头顶名字更新。
- 验收：`/restaurant spawn` 或自然刷新出白名单生物；走到收银机前排队成一条直线、间隔 1 格；右键队首弹需求单，点确定后进入找座位状态。

### 阶段 7：座位、提交与结算闭环
- 内容：`SeatManager`（找/占/放台阶半砖）、无座位时原地等 + 置 Blocked、`WAIT_FOOD` 提交食物校验扣物品、`EATING` 计时与头顶倒计时、`PayoutCalculator` 自动入账、声望结算、超时生气离开与扣声望、`LEAVING_*` 回门口消失。
- 验收：完整一单跑通：确认→找座→等待文字→提交食物→进食→进账+声望涨；故意不交 → 超时生气离开 + 声望跌；没座位时收银机拒绝新点单。

### 阶段 8：持久化恢复、命令与配置收尾
- 内容：重载后按 `PersistentData` 续跑状态机、清理失效队列 UUID、`/restaurant` 全套命令（`info/show/rep set/clearqueue/spawn/list`）、配置全部接上并能读改动、`zh_cn`/`en_us` 文本补齐、验收清单逐条自测。
- 验收：开单中途退出重进状态不丢；命令全部可用；改配置（如 `waitTicks`、`mineralValues`）行为随之变化；最终 `mc_build` 出 jar。
