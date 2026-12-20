# 大和号三联装阳电子冲击炮

[标准装配](../MociShipPack/data/variants/Moci_Yamato_Base.variant)的三座主炮共用切弹设置，默认按 B 切换，可在 LunaLib 设置中改键。每座炮塔预热 0.55 秒，三管同帧齐射，同一轮使用同一种弹药。每发基础伤害 800。两种弹药的基础射程和弹速分别读取[武器表](../MociShipPack/data/weapons/weapon_data.csv)中 `Moci_Yamato_maingun` 和 `Moci_Yamato_maingun_HE` 两行。

[切弹脚本](../src/data/scripts/weapons/units/Moci_YamatoMainGunAmmoSwitch.java)在每座炮塔每轮开火时播放一次出膛音。[音效表](../MociShipPack/data/config/sounds.json)中 `moci_wpn_yamato_maingun_01` 对应阳电子冲击炮，`moci_wpn_yamato_maingun_02` 对应三式防空弹，各有六组音调和音量。当前素材为[舰炮重击（阳电子）](../MociShipPack/sounds/moci/effects/weapon/moci_wpn_yamato_maingun_01.ogg)和[深雷滚动（三式弹）](../MociShipPack/sounds/moci/effects/weapon/moci_wpn_yamato_maingun_02.ogg)。

## 阳电子冲击炮

[阳电子弹体](../MociShipPack/data/weapons/proj/Moci_Yamato_maingun_shot.proj)保留原生碰撞，弹体颜色透明。[齐射脚本](../src/data/scripts/weapons/render/Moci_YamatoPositronVolley.java)跟踪各炮管的弹体，处理飞行和命中效果。击盾造成动能伤害，击中非战机舰体时转为高爆伤害。

## 三式防空弹

[三式弹体](../MociShipPack/data/weapons/proj/Moci_Yamato_maingun_shot_HE.proj)使用原生 `PROXIMITY_FUSE`。战机近炸距离为 85，导弹为 48，普通舰船为 0。未命中时，炮弹飞到实际射程末端进入淡出，引擎在这一刻引爆。射程加成由引擎计算。

近炸和射程末端空爆共用 `explosionSpec`。爆炸半径 200，核心半径 125，边缘伤害减至一半，不误伤友军。引擎结算伤害并播放 `explosion_flak` 爆音。已造成直接伤害的炮弹不会再触发引信。

- 引信触发时，[旧版空爆回调](../src/data/scripts/weapons/onhit/Moci_YamatoHEExplosionEffect.java)绘制直径 80 的闪光、12 组火烟和 20 点余烬。未命中时只显示这套效果。
- 弹体直击时，[三式弹脚本](../src/data/scripts/weapons/render/Moci_YamatoType3.java)在命中点绘制大火球和白色闪光。击盾也会显示。直击舰体保留火花、碎片和推力。
- 引信爆炸波及目标时，`behaviorSpec.onHitEffect` 在爆心补上同样的大火球。每个爆炸实体只显示一次，即使同时击中多个目标。特效不追加伤害或推力。

## 复验方法

- 运行 `python scripts/test_yamato_volley.py` 检查引信配置、齐射时序和弹药消耗。
- 实机用标准装配切到三式弹，单座炮塔朝空旷处开火。核对三发各在实际射程末端引爆。三发在画面上可能重叠。
- 分别直击护盾和裸甲，核对大火球，并确认没有追加范围伤害。另用战机和导弹检查提前近炸。切回阳电子冲击炮后核对弹种和出膛音。

原作分镜参考为《超级机器人大战 V》大和号（`u557`），冲击炮为 `w736_11640`，三式弹为 `w737_11642`。脉冲弹的三管出光可看 L5，弹头与长尾可看 L8。
