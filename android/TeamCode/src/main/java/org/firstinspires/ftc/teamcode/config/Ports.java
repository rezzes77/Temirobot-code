package org.firstinspires.ftc.teamcode.config;

import java.util.EnumMap;
import org.firstinspires.ftc.teamcode.config.Profile.Role;
import org.firstinspires.ftc.teamcode.config.Profile.Pin;
import org.firstinspires.ftc.teamcode.config.Profile.Layout;

/** Detect aliases, crossed roles, duplicate physical addresses, and unconfirmed mappings. */
public final class Ports {
    public static final class Device {
        public final Object handle, controller;
        public final int port;
        public final String address;
        public Device(Object handle, Object controller, int port, String address) {
            this.handle = handle; this.controller = controller; this.port = port;
            this.address = address == null || address.trim().isEmpty() ? "" : address;
        }
        boolean same(Device d, boolean sameType) {
            return handle == d.handle || (sameType && ((controller != null && controller == d.controller
                && port >= 0 && port == d.port) || (!address.isEmpty() && address.equals(d.address))));
        }
    }
    public interface Lookup { Device find(Role role, String name); }
    public final EnumMap<Role, Device> found = new EnumMap<>(Role.class);
    private final EnumMap<Role, String> blocks = new EnumMap<>(Role.class);
    private final EnumMap<Role, String> lookupErrors = new EnumMap<>(Role.class);
    public String conflict = "";
    public final Profile p;

    public Ports(Profile p, Lookup lookup) {
        this.p = p;
        for (Role role : Role.values()) {
            // Inspect all named DC motors for collisions, including the disabled spinner.
            boolean manualOutput=p.manualByName && (role==Role.INTAKE || role.roller() || role==Role.GATE);
            if (p.wheelsByName && !role.motor() && !manualOutput) {
                blocks.put(role,p.manualByName ? "UNUSED" : "DRIVE_ONLY");
                continue;
            }
            Pin pin = p.pins.get(role);
            Device first,other;
            try {
                first=pin.name.isEmpty()?null:lookup.find(role,pin.name);
                other=pin.alias.isEmpty()?null:lookup.find(role,pin.alias);
            } catch (RuntimeException failure) {
                // Unknown identity is different from an absent optional device. In particular
                // never fall back to another actuator alias after a failed bus read.
                String why="MAP_ERROR "+role+" "+failure.getClass().getSimpleName();
                lookupErrors.put(role,why);
                blocks.put(role,why);
                continue;
            }
            if (first != null && other != null && !first.same(other, true)) conflict = "ALIAS " + role;
            Device d = first == null ? other : first;
            for (Role r : found.keySet()) {
                if (d != null && d.same(found.get(r), role.type().equals(r.type()))) conflict = "DUP " + r + "/" + role;
            }
            if (d == null) { blocks.put(role, "MISSING " + role); continue; }
            found.put(role, d);
            if (p.wheelsByName) {
                if (!role.wheel() && !manualOutput) blocks.put(role,p.manualByName ? "DISABLED" : "DRIVE_ONLY");
                else if (role.motor() && pin.sign!=1 && pin.sign!=-1) blocks.put(role,"SIGN "+role);
            } else if (pin.connection.isEmpty()) blocks.put(role, "UNVERIFIED " + role);
            else if (!pin.connection.equals(d.address)) conflict = "PORT " + role;
            else if ((role.motor() || role.type().equals("DIGITAL")) && pin.sign != 1 && pin.sign != -1)
                blocks.put(role, "SIGN " + role);
        }
        if (!lookupErrors.isEmpty()) conflict=lookupErrors.values().iterator().next();
    }
    public String lookupError(Role role) { return lookupErrors.get(role); }
    public String block(Role r) {
        if (lookupErrors.containsKey(r)) return lookupErrors.get(r);
        if (!conflict.isEmpty()) return conflict;
        if (blocks.containsKey(r)) return blocks.get(r);
        Pin pin=p.pins.get(r);
        if (!p.wheelsByName && !found.get(r).address.equals(pin.connection)) return "PORT " + r;
        if ((r.motor() || r.type().equals("DIGITAL")) && pin.sign!=1 && pin.sign!=-1) return "SIGN " + r;
        return "";
    }
    public boolean ok(Role r) { return block(r).isEmpty(); }
    public boolean uses(Role r) {
        return r.wheel() && (p.layout != Layout.DIFFERENTIAL_2 || r == Role.FL || r == Role.FR);
    }
    public String driveBlock() {
        if (!conflict.isEmpty()) return conflict;
        if (!p.driveOk()) return "DRIVE_PROFILE";
        for (Role r : Role.values()) if (uses(r) && !ok(r)) return block(r);
        return "";
    }
    public String intakeReason() {
        if (p.manualByName) return block(Role.INTAKE);
        String why=p.mechanisms.intakeBlock();
        if (!why.isEmpty()) return why;
        if (!ok(Role.INTAKE)) return block(Role.INTAKE);
        return p.mechanisms.entrySensor ? block(Role.ENTRY) : "";
    }
    public String rollerReason() {
        // Manual shooting requires the complete pair and gate, independently of the intake.
        if (p.manualByName) {
            if (!ok(Role.LEFT)) return block(Role.LEFT);
            if (!ok(Role.RIGHT)) return block(Role.RIGHT);
            return block(Role.GATE);
        }
        String why=p.mechanisms.rollerBlock();
        if (!why.isEmpty()) return why;
        return !ok(Role.LEFT) ? block(Role.LEFT) : block(Role.RIGHT);
    }
    public String feedReason() {
        if (p.manualByName) return rollerReason();
        String why=p.mechanisms.feedBlock();
        if (!why.isEmpty()) return why;
        if (!rollers()) return rollerReason();
        if (p.mechanisms.entrySensor && !ok(Role.ENTRY)) return block(Role.ENTRY);
        if (!ok(Role.GATE)) return block(Role.GATE);
        if (!ok(Role.EXIT)) return block(Role.EXIT);
        if (p.mechanisms.homeSensor && !ok(Role.HOME)) return block(Role.HOME);
        if (p.mechanisms.ballSensor && !ok(Role.BALL)) return block(Role.BALL);
        return p.mechanisms.feeder == org.firstinspires.ftc.teamcode.scoring.Mechanisms.Feeder.GATE_AND_INTAKE
                ? intakeReason() : "";
    }
    public boolean intake() { return intakeReason().isEmpty(); }
    public boolean rollers() { return rollerReason().isEmpty(); }
    public boolean feed() { return feedReason().isEmpty(); }
}
