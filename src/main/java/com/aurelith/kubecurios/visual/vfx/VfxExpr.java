package com.aurelith.kubecurios.visual.vfx;

import dev.latvian.mods.rhino.Wrapper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

/**
 * Zero-GC compiled scalar math expression engine for VFX properties.
 * Compiles once into a compact flat bytecode array evaluated over a reusable double stack.
 */
public final class VfxExpr {
    public static final int MAX_LENGTH = 256;
    public static final int MAX_NODES = 128;
    public static final int MAX_STACK = 64;
    private static final ThreadLocal<double[]> SCRATCH_STACK = ThreadLocal.withInitial(() -> new double[MAX_STACK]);

    public static final VfxExpr ZERO = ofConstant(0.0);
    public static final VfxExpr ONE = ofConstant(1.0);

    public static final StreamCodec<RegistryFriendlyByteBuf, VfxExpr> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public VfxExpr decode(RegistryFriendlyByteBuf buf) {
            boolean constant = buf.readBoolean();
            if (constant) {
                return ofConstant(buf.readDouble());
            }
            String src = buf.readUtf(MAX_LENGTH);
            return compile(src);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, VfxExpr value) {
            if (value.isConstant()) {
                buf.writeBoolean(true);
                buf.writeDouble(value.constantValue);
            } else {
                buf.writeBoolean(false);
                buf.writeUtf(value.source, MAX_LENGTH);
            }
        }
    };

    // Opcodes
    private static final byte OP_CONST = 1;
    private static final byte OP_VAR = 2;
    private static final byte OP_NEG = 3;
    private static final byte OP_ADD = 4;
    private static final byte OP_SUB = 5;
    private static final byte OP_MUL = 6;
    private static final byte OP_DIV = 7;
    private static final byte OP_MOD = 8;
    private static final byte OP_POW = 9;
    private static final byte OP_SIN = 10;
    private static final byte OP_COS = 11;
    private static final byte OP_TAN = 12;
    private static final byte OP_ABS = 13;
    private static final byte OP_SQRT = 14;
    private static final byte OP_FRACT = 15;
    private static final byte OP_FLOOR = 16;
    private static final byte OP_CEIL = 17;
    private static final byte OP_MIN = 18;
    private static final byte OP_MAX = 19;
    private static final byte OP_MOD_FN = 20;
    private static final byte OP_HASH = 21;
    private static final byte OP_CLAMP = 22;
    private static final byte OP_LERP = 23;
    private static final byte OP_SMOOTHSTEP = 24;
    private static final byte OP_ITEM_DATA = 25;
    private static final byte OP_UNIFORM = 26;

    // Frame-level variable indices
    private static final int VAR_T = 0;
    private static final int VAR_P = 1;
    private static final int VAR_WORLD_TIME = 2;
    private static final int VAR_COUNT = 3;
    private static final int VAR_HP = 4;
    private static final int VAR_MAX_HP = 5;
    private static final int VAR_HP_RATIO = 6;
    private static final int VAR_SPEED = 7;
    private static final int VAR_VY = 8;
    private static final int VAR_SNEAKING = 9;
    private static final int VAR_IN_AIR = 10;
    private static final int VAR_SWING = 11;
    private static final int VAR_DIST = 12;
    private static final int VAR_CAM_DIST = 13;
    // Per-vertex / per-instance variable indices
    private static final int VAR_U = 14;
    private static final int VAR_THETA = 15;
    private static final int VAR_LAG = 16;
    private static final int VAR_I = 17;

    private final String source;
    private final boolean constant;
    private final double constantValue;
    private final boolean perFrame;
    private final byte[] ops;
    private final int[] argIdx;
    private final double[] consts;
    private final String[] keys;

    private VfxExpr(String source, boolean constant, double constantValue, boolean perFrame,
                    byte[] ops, int[] argIdx, double[] consts, String[] keys) {
        this.source = source;
        this.constant = constant;
        this.constantValue = constantValue;
        this.perFrame = perFrame;
        this.ops = ops;
        this.argIdx = argIdx;
        this.consts = consts;
        this.keys = keys;
    }

    public static VfxExpr ofConstant(double value) {
        double safe = Double.isFinite(value) ? value : 0.0;
        return new VfxExpr(Double.toString(safe), true, safe, true, new byte[0], new int[0], new double[0], new String[0]);
    }

    public static VfxExpr compile(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("VFX expression must not be null");
        }
        String src = raw.strip();
        if (src.isEmpty()) {
            throw new IllegalArgumentException("VFX expression must not be empty");
        }
        if (src.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("VFX expression exceeds max length " + MAX_LENGTH + " (" + src.length() + ")");
        }
        var parser = new Parser(src);
        var expr = parser.parse();
        return expr;
    }

    public static VfxExpr fromObject(@Nullable Object raw, double fallback) {
        Object unwrapped = Wrapper.unwrapped(raw);
        if (unwrapped == null) {
            return ofConstant(fallback);
        }
        if (unwrapped instanceof Number n) {
            double v = n.doubleValue();
            if (!Double.isFinite(v)) {
                throw new IllegalArgumentException("VFX numeric value must be finite");
            }
            return ofConstant(v);
        }
        if (unwrapped instanceof CharSequence cs) {
            return compile(cs.toString());
        }
        if (unwrapped instanceof VfxExpr expr) {
            return expr;
        }
        throw new IllegalArgumentException("Expected number or math expression string, got " + unwrapped.getClass().getSimpleName());
    }

    public String source() {
        return source;
    }

    public boolean isConstant() {
        return constant;
    }

    public double constantValue() {
        return constantValue;
    }

    /** True when the expression does not reference per-vertex/per-instance variables (u, theta, lag, i). */
    public boolean isPerFrame() {
        return perFrame;
    }

    public double eval(EvalContext ctx) {
        if (constant) {
            return constantValue;
        }
        double[] stack = SCRATCH_STACK.get();
        int sp = 0;
        byte[] ops = this.ops;
        int[] argIdx = this.argIdx;
        double[] consts = this.consts;
        for (int pc = 0; pc < ops.length; pc++) {
            switch (ops[pc]) {
                case OP_CONST -> stack[sp++] = consts[argIdx[pc]];
                case OP_VAR -> stack[sp++] = ctx.readVar(argIdx[pc]);
                case OP_NEG -> stack[sp - 1] = -stack[sp - 1];
                case OP_ADD -> {
                    double b = stack[--sp];
                    stack[sp - 1] += b;
                }
                case OP_SUB -> {
                    double b = stack[--sp];
                    stack[sp - 1] -= b;
                }
                case OP_MUL -> {
                    double b = stack[--sp];
                    stack[sp - 1] *= b;
                }
                case OP_DIV -> {
                    double b = stack[--sp];
                    stack[sp - 1] = b == 0.0 ? 0.0 : stack[sp - 1] / b;
                }
                case OP_MOD -> {
                    double b = stack[--sp];
                    stack[sp - 1] = b == 0.0 ? 0.0 : stack[sp - 1] % b;
                }
                case OP_POW -> {
                    double b = stack[--sp];
                    stack[sp - 1] = Math.pow(stack[sp - 1], b);
                }
                case OP_SIN -> stack[sp - 1] = Math.sin(stack[sp - 1]);
                case OP_COS -> stack[sp - 1] = Math.cos(stack[sp - 1]);
                case OP_TAN -> stack[sp - 1] = Math.tan(stack[sp - 1]);
                case OP_ABS -> stack[sp - 1] = Math.abs(stack[sp - 1]);
                case OP_SQRT -> {
                    double a = stack[sp - 1];
                    stack[sp - 1] = a <= 0.0 ? 0.0 : Math.sqrt(a);
                }
                case OP_FRACT -> {
                    double a = stack[sp - 1];
                    stack[sp - 1] = a - Math.floor(a);
                }
                case OP_FLOOR -> stack[sp - 1] = Math.floor(stack[sp - 1]);
                case OP_CEIL -> stack[sp - 1] = Math.ceil(stack[sp - 1]);
                case OP_MIN -> {
                    double b = stack[--sp];
                    stack[sp - 1] = Math.min(stack[sp - 1], b);
                }
                case OP_MAX -> {
                    double b = stack[--sp];
                    stack[sp - 1] = Math.max(stack[sp - 1], b);
                }
                case OP_MOD_FN -> {
                    double b = stack[--sp];
                    double a = stack[sp - 1];
                    stack[sp - 1] = b == 0.0 ? 0.0 : a - b * Math.floor(a / b);
                }
                case OP_HASH -> {
                    double b = stack[--sp];
                    double a = stack[sp - 1];
                    double raw = Math.sin(a * 127.1 + b * 311.7) * 43758.5453123;
                    stack[sp - 1] = raw - Math.floor(raw);
                }
                case OP_CLAMP -> {
                    double hi = stack[--sp];
                    double lo = stack[--sp];
                    double x = stack[sp - 1];
                    if (lo > hi) {
                        double tmp = lo;
                        lo = hi;
                        hi = tmp;
                    }
                    stack[sp - 1] = Math.max(lo, Math.min(hi, x));
                }
                case OP_LERP -> {
                    double f = stack[--sp];
                    double b = stack[--sp];
                    double a = stack[sp - 1];
                    stack[sp - 1] = a + (b - a) * f;
                }
                case OP_SMOOTHSTEP -> {
                    double x = stack[--sp];
                    double e1 = stack[--sp];
                    double e0 = stack[sp - 1];
                    double denom = e1 - e0;
                    if (denom == 0.0) {
                        stack[sp - 1] = x >= e1 ? 1.0 : 0.0;
                    } else {
                        double t = Math.max(0.0, Math.min(1.0, (x - e0) / denom));
                        stack[sp - 1] = t * t * (3.0 - 2.0 * t);
                    }
                }
                case OP_ITEM_DATA -> {
                    double fb = stack[sp - 1];
                    stack[sp - 1] = ctx.itemData == null ? fb : ctx.itemData.get(keys[argIdx[pc]], fb);
                }
                case OP_UNIFORM -> {
                    double fb = stack[sp - 1];
                    stack[sp - 1] = ctx.uniform == null ? fb : ctx.uniform.get(keys[argIdx[pc]], fb);
                }
                default -> throw new IllegalStateException("Unknown VfxExpr opcode: " + ops[pc]);
            }
        }
        double result = stack[0];
        return Double.isFinite(result) ? result : 0.0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VfxExpr other)) return false;
        if (constant && other.constant) {
            return Double.compare(constantValue, other.constantValue) == 0;
        }
        return constant == other.constant && source.equals(other.source);
    }

    @Override
    public int hashCode() {
        return constant ? Objects.hash(true, constantValue) : Objects.hash(false, source);
    }

    @Override
    public String toString() {
        return source;
    }

    @FunctionalInterface
    public interface KeyedLookup {
        double get(String key, double fallback);
    }

    /** Reusable evaluation state to avoid per-vertex allocations. */
    public static final class EvalContext {
        public double t;
        public double p;
        public double worldTime;
        public double count;
        public double hp;
        public double maxHp;
        public double hpRatio;
        public double speed;
        public double vy;
        public double sneaking;
        public double inAir;
        public double swing;
        public double dist;
        public double camDist;

        public double u;
        public double theta;
        public double lag;
        public double i;

        public @Nullable KeyedLookup itemData;
        public @Nullable KeyedLookup uniform;

        public void reset() {
            t = p = worldTime = count = 0.0;
            hp = maxHp = hpRatio = speed = vy = 0.0;
            sneaking = inAir = swing = dist = camDist = 0.0;
            u = theta = lag = i = 0.0;
            itemData = null;
            uniform = null;
        }

        /** Lightweight zero-array copy for deferred SubmitNodeCollector callbacks. */
        public EvalContext snapshot() {
            var copy = new EvalContext();
            copy.t = t;
            copy.p = p;
            copy.worldTime = worldTime;
            copy.count = count;
            copy.hp = hp;
            copy.maxHp = maxHp;
            copy.hpRatio = hpRatio;
            copy.speed = speed;
            copy.vy = vy;
            copy.sneaking = sneaking;
            copy.inAir = inAir;
            copy.swing = swing;
            copy.dist = dist;
            copy.camDist = camDist;
            copy.u = u;
            copy.theta = theta;
            copy.lag = lag;
            copy.i = i;
            copy.itemData = itemData;
            copy.uniform = uniform;
            return copy;
        }

        double readVar(int id) {
            return switch (id) {
                case VAR_T -> t;
                case VAR_P -> p;
                case VAR_WORLD_TIME -> worldTime;
                case VAR_COUNT -> count;
                case VAR_HP -> hp;
                case VAR_MAX_HP -> maxHp;
                case VAR_HP_RATIO -> hpRatio;
                case VAR_SPEED -> speed;
                case VAR_VY -> vy;
                case VAR_SNEAKING -> sneaking;
                case VAR_IN_AIR -> inAir;
                case VAR_SWING -> swing;
                case VAR_DIST -> dist;
                case VAR_CAM_DIST -> camDist;
                case VAR_U -> u;
                case VAR_THETA -> theta;
                case VAR_LAG -> lag;
                case VAR_I -> i;
                default -> 0.0;
            };
        }
    }

    private static final class Parser {
        private final String src;
        private int pos;
        private int nodeCount;
        private boolean perFrame = true;
        private boolean usesDynamic = false;
        private int curDepth;
        private int maxDepth;

        private final List<Byte> ops = new ArrayList<>();
        private final List<Integer> argIdx = new ArrayList<>();
        private final List<Double> consts = new ArrayList<>();
        private final List<String> keys = new ArrayList<>();

        Parser(String src) {
            this.src = src;
        }

        VfxExpr parse() {
            parseAdd();
            skipWs();
            if (pos < src.length()) {
                throw error("Unexpected character '" + src.charAt(pos) + "' at index " + pos);
            }
            if (ops.size() == 1 && ops.getFirst() == OP_CONST && !usesDynamic) {
                return ofConstant(consts.get(argIdx.getFirst()));
            }
            byte[] opArr = new byte[ops.size()];
            int[] idxArr = new int[argIdx.size()];
            double[] constArr = new double[consts.size()];
            for (int k = 0; k < opArr.length; k++) {
                opArr[k] = ops.get(k);
                idxArr[k] = argIdx.get(k);
            }
            for (int k = 0; k < constArr.length; k++) {
                constArr[k] = consts.get(k);
            }
            return new VfxExpr(src, false, 0.0, perFrame, opArr, idxArr, constArr, keys.toArray(String[]::new));
        }

        private void emit(byte op, int idx, int stackDelta) {
            if (++nodeCount > MAX_NODES) {
                throw error("VFX expression exceeds max node count " + MAX_NODES);
            }
            curDepth += stackDelta;
            if (curDepth > maxDepth) {
                maxDepth = curDepth;
                if (maxDepth > MAX_STACK) {
                    throw error("VFX expression exceeds max stack depth " + MAX_STACK);
                }
            }
            ops.add(op);
            argIdx.add(idx);
        }

        private void emitConst(double value) {
            if (!Double.isFinite(value)) {
                throw error("Non-finite numeric constant");
            }
            int idx = consts.size();
            consts.add(value);
            emit(OP_CONST, idx, 1);
        }

        private void parseAdd() {
            parseMul();
            while (true) {
                skipWs();
                if (match('+')) {
                    parseMul();
                    emit(OP_ADD, 0, -1);
                } else if (match('-')) {
                    parseMul();
                    emit(OP_SUB, 0, -1);
                } else {
                    break;
                }
            }
        }

        private void parseMul() {
            parseUnary();
            while (true) {
                skipWs();
                if (match('*')) {
                    parseUnary();
                    emit(OP_MUL, 0, -1);
                } else if (match('/')) {
                    parseUnary();
                    emit(OP_DIV, 0, -1);
                } else if (match('%')) {
                    parseUnary();
                    emit(OP_MOD, 0, -1);
                } else {
                    break;
                }
            }
        }

        private void parseUnary() {
            skipWs();
            if (match('-')) {
                parseUnary();
                emit(OP_NEG, 0, 0);
            } else if (match('+')) {
                parseUnary();
            } else {
                parsePow();
            }
        }

        private void parsePow() {
            parsePrimary();
            skipWs();
            if (match('^')) {
                // Right-associative; using parseUnary allows 2^-3 and keeps -2^2 == -(2^2).
                parseUnary();
                emit(OP_POW, 0, -1);
            }
        }

        private void parsePrimary() {
            skipWs();
            if (pos >= src.length()) {
                throw error("Unexpected end of expression");
            }
            char ch = src.charAt(pos);
            if (ch == '(') {
                pos++;
                parseAdd();
                skipWs();
                if (!match(')')) {
                    throw error("Expected ')' at index " + pos);
                }
                return;
            }
            if (Character.isDigit(ch) || ch == '.') {
                parseNumber();
                return;
            }
            if (Character.isLetter(ch) || ch == '_') {
                parseIdent();
                return;
            }
            throw error("Unexpected character '" + ch + "' at index " + pos);
        }

        private void parseNumber() {
            int start = pos;
            boolean seenDot = false;
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (Character.isDigit(c)) {
                    pos++;
                } else if (c == '.' && !seenDot) {
                    seenDot = true;
                    pos++;
                } else {
                    break;
                }
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                int expStart = pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                int digits = 0;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                    digits++;
                }
                if (digits == 0) {
                    pos = expStart;
                }
            }
            String token = src.substring(start, pos);
            try {
                emitConst(Double.parseDouble(token));
            } catch (NumberFormatException ex) {
                throw error("Invalid number '" + token + "' at index " + start);
            }
        }

        private void parseIdent() {
            int start = pos;
            while (pos < src.length() && (Character.isLetterOrDigit(src.charAt(pos)) || src.charAt(pos) == '_')) {
                pos++;
            }
            String ident = src.substring(start, pos);
            skipWs();
            if (match('(')) {
                parseFunction(ident);
                return;
            }
            String lower = ident.toLowerCase(Locale.ROOT);
            switch (lower) {
                case "pi" -> emitConst(Math.PI);
                case "tau" -> emitConst(Math.TAU);
                case "e" -> emitConst(Math.E);
                case "t" -> emitVar(VAR_T, true);
                case "p" -> emitVar(VAR_P, true);
                case "worldtime" -> emitVar(VAR_WORLD_TIME, true);
                case "count" -> emitVar(VAR_COUNT, true);
                case "hp" -> emitVar(VAR_HP, true);
                case "maxhp" -> emitVar(VAR_MAX_HP, true);
                case "hpratio" -> emitVar(VAR_HP_RATIO, true);
                case "speed" -> emitVar(VAR_SPEED, true);
                case "vy" -> emitVar(VAR_VY, true);
                case "sneaking" -> emitVar(VAR_SNEAKING, true);
                case "inair" -> emitVar(VAR_IN_AIR, true);
                case "swing" -> emitVar(VAR_SWING, true);
                case "dist" -> emitVar(VAR_DIST, true);
                case "camdist" -> emitVar(VAR_CAM_DIST, true);
                case "u" -> emitVar(VAR_U, false);
                case "theta" -> emitVar(VAR_THETA, false);
                case "lag" -> emitVar(VAR_LAG, false);
                case "i" -> emitVar(VAR_I, false);
                default -> throw error("Unknown variable or constant '" + ident + "'");
            }
        }

        private void emitVar(int varId, boolean isFrameVar) {
            usesDynamic = true;
            if (!isFrameVar) {
                perFrame = false;
            }
            emit(OP_VAR, varId, 1);
        }

        private void parseFunction(String rawName) {
            String name = rawName.toLowerCase(Locale.ROOT);
            if (name.equals("itemdata") || name.equals("uniform")) {
                String key = parseStringLiteral();
                skipWs();
                if (!match(',')) {
                    throw error("Function '" + rawName + "' expects (key, fallback)");
                }
                parseAdd();
                expectCloseParen(rawName);
                usesDynamic = true;
                int keyIdx = keys.size();
                keys.add(key);
                emit(name.equals("itemdata") ? OP_ITEM_DATA : OP_UNIFORM, keyIdx, 0);
                return;
            }
            switch (name) {
                case "sin" -> parseArgsAndEmit(rawName, 1, OP_SIN);
                case "cos" -> parseArgsAndEmit(rawName, 1, OP_COS);
                case "tan" -> parseArgsAndEmit(rawName, 1, OP_TAN);
                case "abs" -> parseArgsAndEmit(rawName, 1, OP_ABS);
                case "sqrt" -> parseArgsAndEmit(rawName, 1, OP_SQRT);
                case "fract" -> parseArgsAndEmit(rawName, 1, OP_FRACT);
                case "floor" -> parseArgsAndEmit(rawName, 1, OP_FLOOR);
                case "ceil" -> parseArgsAndEmit(rawName, 1, OP_CEIL);
                case "pow" -> parseArgsAndEmit(rawName, 2, OP_POW);
                case "min" -> parseArgsAndEmit(rawName, 2, OP_MIN);
                case "max" -> parseArgsAndEmit(rawName, 2, OP_MAX);
                case "mod" -> parseArgsAndEmit(rawName, 2, OP_MOD_FN);
                case "hash" -> parseArgsAndEmit(rawName, 2, OP_HASH);
                case "clamp" -> parseArgsAndEmit(rawName, 3, OP_CLAMP);
                case "lerp" -> parseArgsAndEmit(rawName, 3, OP_LERP);
                case "smoothstep" -> parseArgsAndEmit(rawName, 3, OP_SMOOTHSTEP);
                default -> throw error("Unknown function '" + rawName + "'");
            }
        }

        private void parseArgsAndEmit(String name, int arity, byte op) {
            for (int k = 0; k < arity; k++) {
                if (k > 0) {
                    skipWs();
                    if (!match(',')) {
                        throw error("Function '" + name + "' expects " + arity + " arguments");
                    }
                }
                parseAdd();
            }
            expectCloseParen(name);
            emit(op, 0, 1 - arity);
        }

        private String parseStringLiteral() {
            skipWs();
            if (pos >= src.length()) {
                throw error("Expected quoted string literal");
            }
            char quote = src.charAt(pos);
            if (quote != '"' && quote != '\'') {
                throw error("Expected quoted string literal at index " + pos);
            }
            pos++;
            var sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == quote) {
                    if (sb.isEmpty()) {
                        throw error("Key string literal must not be empty");
                    }
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw error("Unterminated escape sequence");
                    }
                    sb.append(src.charAt(pos++));
                } else {
                    sb.append(c);
                }
            }
            throw error("Unterminated string literal");
        }

        private void expectCloseParen(String name) {
            skipWs();
            if (!match(')')) {
                throw error("Expected ')' closing call to '" + name + "' at index " + pos);
            }
        }

        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }

        private boolean match(char expected) {
            if (pos < src.length() && src.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException("Invalid VFX expression '" + src + "': " + message);
        }
    }

    /** Utility for unit/smoke diagnostics. */
    public static int debugNodeCount(VfxExpr expr) {
        return expr.ops.length;
    }

    /** Returns immutable copy of referenced itemData/uniform keys for inspection. */
    public List<String> referencedKeys() {
        return keys.length == 0 ? List.of() : Arrays.asList(keys.clone());
    }
}
