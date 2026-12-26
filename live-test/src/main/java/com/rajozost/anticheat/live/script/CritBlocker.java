package com.rajozost.anticheat.live.script;

import com.rajozost.anticheat.live.Bot;

/**
 * A crit fight with a sword that wears: a hit on the way down of every jump, and a block right after it. Legit, or
 * NoItemRelease ({@link Bot#noRelease}).
 */
public final class CritBlocker extends Fighter {

    private static final int DIAMOND_SWORD = 276;
    private final boolean cheat;
    private boolean fell;
    private int blockFor;

    public CritBlocker(String targetName, boolean cheat) {
        super(targetName);
        this.cheat = cheat;
        keepDistance = 2.0D;
        maxPitch = 45.0F; // from the top of a jump
    }

    @Override
    public void start(Bot b) {
        super.start(b);
        b.noRelease = cheat;
    }

    @Override
    public void tick(Bot b) {
        super.tick(b);
        int slot = b.hotbarSlotOf(DIAMOND_SWORD);
        if (slot >= 0 && slot != b.heldSlot) {
            b.selectSlot(slot);
        }
        b.attackClicks = 0;
        b.sprintKey = true;
        b.jump = b.onGround() && target(b) != null;
        boolean falls = !b.onGround() && b.p.motionY < -0.1D;
        if (blockFor > 0) {
            blockFor--;
        }
        if (falls && !fell && b.hitEntity != null) {
            b.attackClicks = 1;
            blockFor = 4 + b.random.nextInt(2);
        }
        fell = falls;
        b.useKey = blockFor > 0 && blockFor < 4;
    }
}
