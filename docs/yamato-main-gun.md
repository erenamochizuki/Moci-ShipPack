# 大和号三联装正电子冲击炮交接

标准型大和号的三座主炮共用切弹设置，玩家默认按 B 切换，也可在 LunaLib 设置中改键。两种弹药的单发伤害均为 800，每座炮塔预热 0.55 秒，三管依次发射，间隔 0.45 秒。脉冲弹造成动能伤害，弹速 1400；三式融合弹造成高爆伤害，弹速 700。[武器数据](../MociShipPack/data/weapons/weapon_data.csv) · [标准装配](../MociShipPack/data/variants/Moci_Yamato_Base.variant)

## 脉冲镭射弹

| 环节 | 当前实现 | 调整入口 |
| --- | --- | --- |
| 蓄能与出膛 | 按三根炮管各自的挂点绘制蓄光，当前炮管的亮度更高。开火时在炮管尖端生成蓝白喷流和火花。 | [切弹脚本](../src/data/scripts/weapons/units/Moci_YamatoMainGunAmmoSwitch.java) |
| 飞行 | 原版弹体颜色透明，由同一脚本里的 `PulseBoltRenderer` 绘制四层针梭。GraphicsLib 飞行光源尺寸为 125，强度为 0.8。 | [脉冲弹体](../MociShipPack/data/weapons/proj/Moci_Yamato_maingun_shot.proj) · [光源表](../MociShipPack/data/lights/Moci_light_data.csv) |
| 命中 | 弹体配置的 `onHitEffect` 注册专用回调。击盾产生贴盾折射弧，击甲产生紧凑亮核和金属火花。武器配置的 `everyFrameEffect` 负责切弹和开火表现。 | [命中回调](../src/data/scripts/weapons/onhit/Moci_YamatoPulseOnHitEffect.java) · [主炮配置](../MociShipPack/data/weapons/Moci_Yamato_maingun.wpn) |

## 三式融合弹

用户选定的 B 版“重舰炮烟”在出膛时生成橙白短焰、两侧各 7 团暖灰烟和 12 点火星。切弹脚本在原弹位置生成高爆弹并移除原弹。高爆弹宽 13，辉光半径 32，近炸触发距离 85，爆炸半径 200，核心半径 125。[高爆武器配置](../MociShipPack/data/weapons/Moci_Yamato_maingun_HE.wpn) · [高爆弹体与近炸引信](../MociShipPack/data/weapons/proj/Moci_Yamato_maingun_shot_HE.proj)

引信触发时，引擎结算爆炸伤害，并按 `explosionSpec.sound` 播放一次 `hit_heavy_energy`。Java 回调生成 0.10 秒的爆心、12 组火烟和 20 点余烬。两种弹药各有独立开火音效，每种注册了六组音调和音量。[近炸回调](../src/data/scripts/weapons/onhit/Moci_YamatoHEExplosionEffect.java) · [开火音效](../MociShipPack/data/config/sounds.json)

## 复验方法

用标准装配进入战斗，让目标位于舷侧，使三座炮塔能同时轮射。先用脉冲弹分别命中护盾和裸甲，观察针梭在命中点交接到折射弧或火花。再切换三式弹，核对每发出膛排烟、近炸火云和一次爆音。单炮射击便于听辨单发，三炮轮射便于观察叠射时的亮度和遮挡。

原作分镜参考为《超级机器人大战 V》大和号（`u557`），冲击炮为 `w736_11640`，三式弹为 `w737_11642`。脉冲弹的三管出光可看 L5，弹头与长尾可看 L8。
