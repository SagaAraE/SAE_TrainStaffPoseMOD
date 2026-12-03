package playerpose.client;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.IItemRenderer;
import net.minecraftforge.client.MinecraftForgeClient;
import java.nio.FloatBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * 手持ちアイテムの絵を左右反転して描くための描画部品。
 * ポーズ中のプレイヤーのアイテムを描く一瞬だけ、RenderManager の itemRenderer をこれに差し替える。
 *
 * バニラはアイテムの絵を厚み付きの板として描き、裏面にも同じ絵を貼っている。
 * 次の順で板を動かす（すべて絵の面の中、手の位置 HAND を基準にする）。
 *  1. 手を通る縦の線を軸に180°回して裏面を見せ、絵を左右反転する
 *  2. 絵の「根元の位置」（PoseConfig.itemGripU / itemGripV）が手に来るように平行移動する
 *  3. 手を中心に、絵の面の中で倒す（PoseConfig.itemTiltDeg。マイナスで外側＝腕の向きへ、プラスで内側へ）
 *  4. 手を通り腕の長い方向に沿う線を軸に、ひねる（PoseConfig.itemTwistDeg。手首を捻る動き）
 * 回す中心はいつも手なので、角度を変えても根元は手から離れない。
 *
 * 腕の向きは、アイテムを描く直前（Specials.Pre）に、モデルの腕の角度とその時の行列から
 * 視点の座標系での向きとして求めておき（setArmDirection）、ここで板の座標系へ直して使う。
 *
 * 板の座標系（バニラの ItemRenderer.renderItem で renderItemIn2D を呼ぶ直前）では、
 * 絵は x:0〜1, y:0〜1 に描かれ、テクスチャの左端（u=0）が x=1 側、右端が x=0 側になる。
 * そこへ行くまでの変換 D は固定なので、外側で D・回転・D の逆 を掛けてから元の処理を呼ぶ。
 */
public class FlippedItemRenderer extends ItemRenderer {

    /** 板の厚み（renderItemIn2D の第8引数と同じ） */
    private static final float THICKNESS = 0.0625F;

    /** バニラで手の位置に来る絵の点（テクスチャの左から/上から何割か）。回す中心 */
    private static final float HAND_U = 0.1875F;
    private static final float HAND_V = 0.8125F;

    /**
     * 今描いているアイテムを持つ手が右手なら +1、左手なら -1。
     * 「外側へ回す」向きが左右の手で逆になるので、差し替える側（PoseRenderHandler）が設定する。
     */
    public static float handSign = 1.0F;

    /** true の間は手持ちアイテムを何も描かない（hiddenItemPoses のポーズ） */
    public static boolean hideItems;

    /** 腕の長い方向（視点の座標系）。求められなかったときは null */
    private static float[] armDirEye;

    private static final FloatBuffer MATRIX = BufferUtils.createFloatBuffer(16);

    /**
     * 今の行列（体の座標系）と腕の角度（ラジアン、ModelRenderer と同じ Z→Y→X の順）から、
     * 腕の長い方向を視点の座標系で求めて覚えておく。
     */
    public static void setArmDirection(float rotX, float rotY, float rotZ) {
        // 腕の中では +Y が腕の先の向き。Z・Y・X の順に回す（行列としては Rz·Ry·Rx を掛ける）
        float[] d = {0F, 1F, 0F};
        d = rotateX(d, rotX);
        d = rotateY(d, rotY);
        d = rotateZ(d, rotZ);
        float[] m = currentMatrix();
        armDirEye = normalize(mul(m, d));
    }

    public static void clearArmDirection() {
        armDirEye = null;
    }

    public FlippedItemRenderer(Minecraft mc) {
        super(mc);
    }

    @Override
    public void renderItem(EntityLivingBase entity, ItemStack stack, int pass) {
        if (hideItems) {
            return; // 見た目だけ消す（持ったまま・使える）
        }
        if (!canFlip(stack)) {
            super.renderItem(entity, stack, pass);
            return;
        }
        // テクスチャ座標 (u, v) → 板の座標 (1-u, 1-v)
        float handX = 1.0F - HAND_U;
        float handY = 1.0F - HAND_V;
        // 反転後の根元の位置は (2*handX - gripX, gripY)。それを手 (handX, handY) へ動かす量
        float shiftX = (1.0F - PoseConfig.itemGripU) - handX;
        float shiftY = handY - (1.0F - PoseConfig.itemGripV);
        float centerZ = -THICKNESS / 2.0F;
        float tilt = PoseConfig.itemTiltDeg * handSign;

        GL11.glPushMatrix();
        // D：バニラが板を描く直前までに掛ける変換
        GL11.glTranslatef(0.0F, -0.3F, 0.0F);
        GL11.glScalef(1.5F, 1.5F, 1.5F);
        GL11.glRotatef(50.0F, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(335.0F, 0.0F, 0.0F, 1.0F);
        GL11.glTranslatef(-0.9375F, -0.0625F, 0.0F);
        // 4. 腕を軸にひねる（D の座標系での腕の向きを、今の行列から求める）
        float twist = PoseConfig.itemTwistDeg * handSign;
        if (twist != 0.0F && armDirEye != null) {
            float[] axis = normalize(solve(currentMatrix(), armDirEye));
            if (axis != null) {
                GL11.glTranslatef(handX, handY, centerZ);
                GL11.glRotatef(twist, axis[0], axis[1], axis[2]);
                GL11.glTranslatef(-handX, -handY, -centerZ);
            }
        }
        // 3. 手を中心に、絵の面の中で倒す
        if (tilt != 0.0F) {
            GL11.glTranslatef(handX, handY, 0.0F);
            GL11.glRotatef(tilt, 0.0F, 0.0F, 1.0F);
            GL11.glTranslatef(-handX, -handY, 0.0F);
        }
        // 2. 根元を手へ
        GL11.glTranslatef(shiftX, shiftY, 0.0F);
        // 1. 手を通る縦の線を軸に 180°（左右反転）
        GL11.glTranslatef(handX, 0.0F, centerZ);
        GL11.glRotatef(180.0F, 0.0F, 1.0F, 0.0F);
        GL11.glTranslatef(-handX, 0.0F, -centerZ);
        // D の逆
        GL11.glTranslatef(0.9375F, 0.0625F, 0.0F);
        GL11.glRotatef(-335.0F, 0.0F, 0.0F, 1.0F);
        GL11.glRotatef(-50.0F, 0.0F, 1.0F, 0.0F);
        GL11.glScalef(1.0F / 1.5F, 1.0F / 1.5F, 1.0F / 1.5F);
        GL11.glTranslatef(0.0F, 0.3F, 0.0F);
        try {
            super.renderItem(entity, stack, pass);
        } finally {
            GL11.glPopMatrix();
        }
    }

    // ---- 3次元の向きの計算（行列は OpenGL と同じ列優先の 4x4、向きなので平行移動は使わない） ----

    private static float[] currentMatrix() {
        MATRIX.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        float[] m = new float[16];
        MATRIX.get(m);
        return m;
    }

    /** 行列の回転・拡大部分を向き d に掛ける。 */
    private static float[] mul(float[] m, float[] d) {
        return new float[] {
                m[0] * d[0] + m[4] * d[1] + m[8] * d[2],
                m[1] * d[0] + m[5] * d[1] + m[9] * d[2],
                m[2] * d[0] + m[6] * d[1] + m[10] * d[2]};
    }

    /** 行列の回転・拡大部分 A について A·x = e となる x を求める（逆向きの変換）。 */
    private static float[] solve(float[] m, float[] e) {
        float a = m[0], b = m[4], c = m[8];
        float d = m[1], f = m[5], g = m[9];
        float h = m[2], i = m[6], j = m[10];
        float det = a * (f * j - g * i) - b * (d * j - g * h) + c * (d * i - f * h);
        if (Math.abs(det) < 1e-9F) {
            return null;
        }
        float inv = 1.0F / det;
        return new float[] {
                ((f * j - g * i) * e[0] + (c * i - b * j) * e[1] + (b * g - c * f) * e[2]) * inv,
                ((g * h - d * j) * e[0] + (a * j - c * h) * e[1] + (c * d - a * g) * e[2]) * inv,
                ((d * i - f * h) * e[0] + (b * h - a * i) * e[1] + (a * f - b * d) * e[2]) * inv};
    }

    private static float[] normalize(float[] v) {
        if (v == null) {
            return null;
        }
        float len = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (len < 1e-6F) {
            return null;
        }
        return new float[] {v[0] / len, v[1] / len, v[2] / len};
    }

    private static float[] rotateX(float[] v, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[] {v[0], c * v[1] - s * v[2], s * v[1] + c * v[2]};
    }

    private static float[] rotateY(float[] v, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[] {c * v[0] + s * v[2], v[1], -s * v[0] + c * v[2]};
    }

    private static float[] rotateZ(float[] v, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[] {c * v[0] - s * v[1], s * v[0] + c * v[1], v[2]};
    }

    /** 平たい板として描かれるアイテムだけ反転する（ブロック・独自描画のアイテムはそのまま）。 */
    private static boolean canFlip(ItemStack stack) {
        if (stack == null || stack.getItem() == null) {
            return false;
        }
        IItemRenderer custom = MinecraftForgeClient.getItemRenderer(stack, IItemRenderer.ItemRenderType.EQUIPPED);
        if (custom != null) {
            return false;
        }
        if (stack.getItemSpriteNumber() == 0 && stack.getItem() instanceof ItemBlock) {
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block != null && RenderBlocks.renderItemIn3d(block.getRenderType())) {
                return false;
            }
        }
        return true;
    }
}
