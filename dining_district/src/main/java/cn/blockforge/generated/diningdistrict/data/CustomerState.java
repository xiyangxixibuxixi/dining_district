package cn.blockforge.generated.diningdistrict.data;

/**
 * 顾客状态机的 8 个状态（见 PLAN.md）。
 *
 * <p>状态保存在实体的 PersistentData 里，存档重载后由服务端 Tick 事件按状态续跑。</p>
 */
public enum CustomerState {
    /** 从门口走向收银机。 */
    APPROACH_CASHIER,
    /** 在收银机前排队。 */
    QUEUE,
    /** 排到队首，等待玩家确认点单。 */
    ORDERING,
    /** 已确认点单，正在找座位。 */
    FIND_SEAT,
    /** 已落座，等待玩家上菜。 */
    WAIT_FOOD,
    /** 菜上齐了，正在进食计时。 */
    EATING,
    /** 高兴离开（订单完成）。 */
    LEAVING_HAPPY,
    /** 生气离开（等待超时或没座位）。 */
    LEAVING_ANGRY;

    /**
     * 按名称解析状态；无法识别时返回 fallback。
     * 这样以后新增状态、或旧存档里有旧状态名时也不会崩。
     */
    public static CustomerState byName(String name, CustomerState fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        try {
            return CustomerState.valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    public boolean isLeaving() {
        return this == LEAVING_HAPPY || this == LEAVING_ANGRY;
    }
}
