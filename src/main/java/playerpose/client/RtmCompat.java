package playerpose.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.Entity;

/**
 * RTM（KaizPatchX）との連携。RTM が無くても動くように、クラスを直接参照せず名前で判定する。
 *
 * RTM では、運転台（列車を操作する座席）に座ると列車本体（EntityTrainBase の仲間）に直接乗り、
 * 客席に座ると別の座席用エンティティに乗る。乗っているものが列車本体なら「運転台」とみなす。
 * 乗っているかどうかは Minecraft 本体が全員に同期しているので、どのクライアントでも同じ判定になる。
 */
public final class RtmCompat {

    private static final String TRAIN_BASE = "jp.ngt.rtm.entity.train.EntityTrainBase";

    /** クラスごとの判定結果（毎フレーム親クラスをたどらないように覚えておく） */
    private static final Map<Class<?>, Boolean> CACHE = new ConcurrentHashMap<Class<?>, Boolean>();

    private RtmCompat() {
    }

    public static boolean isInDriverSeat(Entity entity) {
        Entity vehicle = entity == null ? null : entity.ridingEntity;
        if (vehicle == null) {
            return false;
        }
        Class<?> cls = vehicle.getClass();
        Boolean cached = CACHE.get(cls);
        if (cached == null) {
            cached = isTrain(cls);
            CACHE.put(cls, cached);
        }
        return cached;
    }

    private static boolean isTrain(Class<?> cls) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            if (TRAIN_BASE.equals(c.getName())) {
                return true;
            }
        }
        return false;
    }
}
