package tests.sim;

/** Event times are match ms. Actor 0..3 = robot, 4..5 = side, 6 = field. */
interface Journal {
    enum Event {
        START, TRANSITION, TELEOP, OPEN, END, SETTLED,
        AUTO, DETOUR, AUTO_STOP, AUTO_DONE, GOAL, AUTO_ASSESSED, TELE_ASSESSED, IDLE,
        CONFIRM_LOAD, TARGET, OFFER, ACK, LOST_ACK, ATTEMPT, PICK, EMPTY, UNKNOWN,
        TRANSFER, HIT, MISS, TIP_PENDING, TIP, RESERVE, FLOWER, BLOCK, DRIVER_STOP,
        STOP, FAULT, RECOVER, CAMERA_LOST, CAMERA_BACK, RULE_CALL, VETO
    }
    void record(int ms,Event event,int actor,int value);
    Journal QUIET=(ms,event,actor,value)->{};
}
