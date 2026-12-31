package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Ratings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * The live snap. All 22 players are moving bodies with their own job and their own eyes, stepped 20 times a second, and
 * the result of the play is whatever happens: nobody knows the yardage when the ball is snapped.
 *
 *  - Legs: acceleration fades as a man nears his top speed, and cuts cost speed, so routes round off and pursuit overruns.
 *  - Coverage reacts late: a man defender sees the receiver a beat ago and guesses he keeps going, so breaks create
 *    separation; zone defenders drop to their spot, pass routes along and break when the ball is thrown.
 *  - The quarterback goes through his reads as routes come open, feels the rush, moves in the pocket and throws to where
 *    the receiver will be. The throw has a real miss distance.
 *  - Blockers and rushers lock up, push each other around, and somebody wins or the ball gets out first.
 *  - Ball carriers pick their way through the bodies in front of them; tacklers take angles and sometimes miss.
 *
 * Ratings, fatigue, the crowd, the game plan and the weather only change how well a man does his job here.
 * Published tracking averages it is tuned against are listed in docs/design/play-movement.md.
 */

/** Everything decided before the snap. Coordinates are yards from the ball: x to the offense's right, y downfield. */
class SnapPlan(
    val off: List<Slot>,
    val def: List<Slot>,
    val isPass: Boolean,
    /** Yards from the line to the goal line and to the back of the end zone. */
    val goalY: Float,
    val backY: Float,
    val rushers: Set<String>,
    val man: Map<String, String>,
    val zones: Map<String, Pt>,
    val deepZones: Set<String>,
    val category: DefCall,
    /** Zone that locks on once routes declare (quarters, Cover 3 match). */
    val matchZone: Boolean = false,
    val routes: List<LiveRoute> = emptyList(),
    /** Route runners in the quarterback's order. */
    val reads: List<String> = emptyList(),
    val passer: String = Slots.QB,
    val passerPath: SampledPath? = null,
    /** Earliest the thrower can throw. */
    val tReady: Float = 0f,
    val screen: Boolean = false,
    /** Quick hot routes: thrown as soon as they come open. */
    val hot: Set<String> = emptySet(),
    /** A back or receiver throwing a trick pass only looks at his first man. */
    val oneRead: Boolean = false,
    /** How long the run fake holds the linebackers and safeties, in seconds (0 = no fake). */
    val fake: Float = 0f,
    val run: RunPlan? = null,
    /** Trick plays: ball handling before the ball gets to its final owner. */
    val script: Map<String, SampledPath> = emptyMap(),
    val scriptBall: ((Float) -> Pt)? = null,
    val tScript: Float = 0f,
    /** Seconds the defense is behind on where the ball is (reverses). */
    val ballLag: Float = 0.1f,
    /** How well the offense executes against this defense on this snap; 0 = even, 1 = a clear advantage. */
    val edge: Float = 0f,
    val freshness: (Slot) -> Float = { 1f },
    /** Rating points added to blockers and to rushers (silent count, crowd, hard count, play action, chips). */
    val blockBonus: Float = 0f,
    val rushBonus: Float = 0f,
    val doubledRusher: String? = null,
    val spy: String? = null,
    /** Defender who leaves his zone to stay over the top of [bracketed]. */
    val bracketer: String? = null,
    val bracketed: String? = null,
    val keyedOn: (Slot) -> Float = { 0f },
    val preferred: (Slot) -> Float = { 0f },
    val accuracyLoss: (Int) -> Float = { 0f },
    val catchLoss: Float = 0f,
    val footing: Float = 1f,
    val getOut: Boolean = false,
    val stayIn: Boolean = false,
    val biters: Set<String> = emptySet(),
    val ladder: Boolean = false,
    /** Corners who play too far inside. */
    val shaders: Set<String> = emptySet(),
    /** The ball comes loose in the backfield at this moment (a botched trick exchange). */
    val fumbleAt: Float = -1f,
)

class RunPlan(
    val carrier: String, val holeX: Float, val scheme: RunScheme, val exchange: Exchange,
    /** Linemen (and others) who pull to the hole. */
    val pullers: Set<String> = emptySet(),
    /** One yard and a cloud of dust: everybody pushes. */
    val push: Boolean = false,
)

enum class Exchange { HANDOFF, TOSS, KEEP, READ, PITCH, SCRIPT }

/** A route as the receiver will really run it: where he is at each step after he releases, and when he makes his last break. */
class LiveRoute(val slot: Slot, val def: RouteDef, val path: SampledPath, val tBreak: Float, val settles: Boolean)

enum class SnapEnd { RUN, SCRAMBLE, COMPLETE, INCOMPLETE, INTERCEPTED, SACK, LADDER_LOOSE }

class SnapOutcomeRaw(
    val end: SnapEnd,
    /** Where the ball is dead (for an interception: where it was caught). */
    val y: Float,
    val touchdown: Boolean,
    val outOfBounds: Boolean,
    val seconds: Float,
    val carrier: Slot?,
    val target: Slot?,
    val cover: Slot?,
    val tackler: Slot?,
    val sacker: Slot?,
    val pressured: Boolean,
    val rusher: Slot?,
    val miss: PassMiss?,
    val airYards: Float,
    /** Interceptions: how far it came back, and whether he took a knee in the end zone. */
    val returned: Float,
    val touchback: Boolean,
    val pitched: Boolean,
    val laddered: Slot?,
    val throwTime: Float?,
    val anim: PlayAnim?,
)

class SnapEngine(private val rng: Random) {
    companion object {
        const val DT = 0.05f
        const val HALF_WIDTH = 26.65f
        /** Room for 20 seconds: a quarterback who scrambles around and then breaks a long one needs more than 14. */
        private const val MAX_STEPS = 430
        private const val MAX_STEP = 0.56f

        // ---- the numbers that matter most, tuned against real FBS box scores and published tracking averages (docs/design/play-movement.md) ----
        /** Ratings are squeezed toward this level by this much before a snap (see [onField]), and more in a mismatch (see [squeeze]). */
        private const val LEVEL = 82f
        private const val GAP = 0.44f
        private const val MISMATCH = 16.0
        /** Chance per second that an average rusher beats an average pass block. */
        private const val PASS_WIN = 0.27f
        /** Chance per second that an average front-seven man gets off an average run block. */
        private const val RUN_SHED = 0.08f
        /** Yards per second an even run block moves the man downfield. */
        private const val DRIVE = 1f
        /** Chance that a man still tied up on a block gets the runner with one arm. */
        private const val ARM = 0.28f
        /** A runner this close makes a blocked defender fight to get off right now. */
        private const val NEAR = 1.2f
        /** Yards of extra room a receiver needs before the quarterback throws to him in a double team. */
        private const val DOUBLED = 1.1f
        /** Chance that an average tackler brings down an average runner when he gets there, and how close he has to get. */
        private const val TACKLE = 0.825f
        private const val TACKLE_REACH = 1.3f
        /** Yards of daylight a quarterback wants before he throws in rhythm, and how much more he wants per yard past nine. */
        private const val SEP_NEED = 2.6f
        /** Quick-game throws go on time, into smaller windows. */
        private const val QUICK_NEED = 1.6f
        private const val DEEP_NEED = 0.09f
        /** How far off an average quarterback's throws land, scaled by distance. */
        private const val THROW_MISS = 2.85f
        /** Receivers' share of top speed while running a route: they run it under control. */
        /** Seconds after the snap when zone defenders stop guarding grass and each take the nearest open man. */
        private const val PLASTER = 2.7f
        private const val ROUTE_PACE = 0.9f

        /** A throw that got there, for measuring against real tracking numbers. Only tests set [onThrow]. */
        internal class Throw(val time: Float, val air: Float, val sep: Float, val route: String, val caught: Boolean, val pressured: Boolean, val screen: Boolean, val yac: Float)
        internal var onThrow: ((Throw) -> Unit)? = null

        private fun sq(v: Int, k: Float) = (LEVEL + (v - LEVEL) * k).roundToInt()

        /**
         * How much of the rating gaps shows up on this snap. Mismatches have diminishing returns: a much better team wins
         * easily, but it doesn't score every time it touches the ball.
         */
        fun squeeze(off: List<Slot>, def: List<Slot>): Float {
            val gap = (off.sumOf { it.player.overall } / off.size.toDouble() - def.sumOf { it.player.overall } / def.size.toDouble()) / MISMATCH
            return (GAP / sqrt(1.0 + gap * gap)).toFloat()
        }

        /**
         * Ratings as they play out on one snap. A 60 and a 90 are both college players: 22 men beating each other adds up
         * fast, so the gaps are narrowed here until talent wins about as often, and by about as much, as it does on real
         * Saturdays.
         */
        fun onField(r: Ratings, k: Float): Ratings {
            return r.copy(
                speed = sq(r.speed, k * 0.9f), acceleration = sq(r.acceleration, k * 0.9f), strength = sq(r.strength, k), agility = sq(r.agility, k), awareness = sq(r.awareness, k),
                throwPower = sq(r.throwPower, k), shortAccuracy = sq(r.shortAccuracy, k), deepAccuracy = sq(r.deepAccuracy, k), decisions = sq(r.decisions, k),
                vision = sq(r.vision, k), elusiveness = sq(r.elusiveness, k), catching = sq(r.catching, k), routeRunning = sq(r.routeRunning, k), release = sq(r.release, k),
                blocking = sq(r.blocking, k), runBlock = sq(r.runBlock, k), passBlock = sq(r.passBlock, k), blockShedding = sq(r.blockShedding, k), tackling = sq(r.tackling, k),
                passRush = sq(r.passRush, k), runStop = sq(r.runStop, k), manCoverage = sq(r.manCoverage, k), zoneCoverage = sq(r.zoneCoverage, k), ballSkills = sq(r.ballSkills, k),
            )
        }

        fun gauss(r: Random): Float {
            val u1 = r.nextDouble().coerceAtLeast(1e-9)
            return (sqrt(-2.0 * ln(u1)) * cos(2 * Math.PI * r.nextDouble())).toFloat()
        }

        /**
         * How a receiver really runs [wps]: he drives off the ball, sinks his hips and slows for each break depending on
         * how sharp it is and how good a route runner he is, then accelerates out of it. Settling routes work back to
         * the ball; the rest keep running until told otherwise.
         */
        fun runRoute(slot: Slot, def: RouteDef, wps: List<Pt>, delay: Float, backY: Float, k: Float, footing: Float = 1f): LiveRoute {
            val b = Body(slot, true, 1f, k, footing)
            // A back slipping out for a screen ends up a few yards behind the line, not level with the quarterback.
            val toLine = def.name == "Screen" && slot.start.y < -2f
            val last = if (toLine) Pt(wps.last().x, max(wps.last().y, -3.6f)) else wps.last()
            val prev = if (wps.size >= 2) wps[wps.size - 2] else slot.start
            val leg = last - prev
            val settles = def.name in SETTLE || (leg.y < -0.2f && def.depth > 0) || (Motion.len(leg) < 2f && def.depth > 0)
            val all = ArrayList(wps)
            all[all.size - 1] = last
            if (toLine) {
                all += Pt((last.x + sign(leg.x) * 3.5f).coerceIn(-24.6f, 24.6f), last.y + 1.2f)
            } else if (settles) {
                val back = Motion.norm(Pt(0f, -5f) - last)
                all += Pt(last.x + back.x * 3f, last.y + back.y * 3f)
            } else {
                val d = Motion.norm(leg)
                val far = last + d * 25f
                // Short stuff to the flat turns up the numbers with room to run; everything else can use the whole field.
                val side = max(if (def.depth <= 1) 21.5f else 24.6f, abs(last.x))
                if (abs(far.x) > side && abs(d.x) > 0.35f) {
                    val edge = side * far.x.sign
                    val k = ((edge - last.x) / d.x).coerceAtLeast(0f)
                    val at = Pt(edge, min(last.y + d.y * k, backY - 1f))
                    if (k > 1f) all += at
                    // A flat, swing or bubble is a short route: he turns up a few yards and looks for the ball, he doesn't become a deep man.
                    all += Pt(edge, min(at.y + (if (def.depth <= 1 && last.y < 3f) 5f else 14f), backY - 1f))
                } else all += Pt(far.x, min(far.y, backY - 1f))
            }
            val rr = b.r.routeRunning
            val pts = ArrayList<Pt>(170)
            var i = 0
            var tBreak = -1f
            var t = 0f
            while (t < 8f) {
                pts += Pt(b.x, b.y)
                if (t >= delay && i < all.size) {
                    val tg = all[i]
                    val dx = tg.x - b.x; val dy = tg.y - b.y
                    val dist = sqrt(dx * dx + dy * dy)
                    val corner = if (i + 1 < all.size) {
                        val a = Motion.norm(tg - (if (i == 0) slot.start else all[i - 1]))
                        val c = Motion.norm(all[i + 1] - tg)
                        val turn = sqrt(((1f - (a.x * c.x + a.y * c.y)) / 2f).coerceIn(0f, 1f)) // sin(half the turn)
                        if (turn < 0.1f) b.top else min(b.top, b.cut * (0.17f + rr * 0.0012f) / turn)
                    } else if (settles) 0.4f else b.top
                    // Once he's where he's going he drifts back toward the quarterback, never standing flat-footed.
                    val v = min(if ((settles || toLine) && i >= wps.size) 2.2f else b.top * ROUTE_PACE, sqrt(corner * corner + 2f * b.cut * 0.75f * max(0f, dist - 0.25f)))
                    if (dist < 0.3f + b.speed() * 0.045f) {
                        if (i == wps.size - 2 || (wps.size == 1 && i == 0)) tBreak = t
                        if (settles && i == wps.size - 1) tBreak = t - 0.05f
                        i++
                    } else b.drive(dx / dist * v, dy / dist * v, 0.82f)
                } else if (t >= delay) b.drive(0f, 0f)
                if (abs(b.x) > 25.2f) { b.x = 25.2f * b.x.sign; b.vx = 0f }
                if (b.y > backY - 0.9f) { b.y = backY - 0.9f; b.vy = min(0f, b.vy) }
                t += DT
            }
            // Straight routes "come open" once he's had time to run past somebody.
            if (tBreak < 0f || wps.size == 1) tBreak = if (settles) tBreak.coerceAtLeast(0.6f) else delay + when {
                def.depth >= 3 -> 2.0f
                def.depth == 0 -> 1.35f
                else -> 1.1f
            } else if (!settles) tBreak += if (def.depth <= 1) 0.12f else 0.25f
            return LiveRoute(slot, def, SampledPath(DT, pts), tBreak, settles)
        }

        private val SETTLE = setOf("Hitch", "Stick", "Curl", "Comeback", "Sit", "Release")

        /** Seconds a throw of [d] yards is in the air: about 20 yards a second, a little faster for a strong arm on a line. */
        fun airTime(d: Float, power: Int): Float = 0.12f + d / (18.5f + (power - 70) * 0.05f + ((24f - d) * 0.45f).coerceIn(0f, 4.5f)) + max(0f, d - 22f) * 0.012f
    }

    /** One player. */
    class Body(val slot: Slot, val offense: Boolean, val fresh: Float, k: Float, footing: Float = 1f) {
        val p: Player get() = slot.player
        val r = onField(slot.player.ratings, k)
        val key = slot.key
        var x = slot.start.x; var y = slot.start.y
        var vx = 0f; var vy = 0f
        val top = (4.8f + r.speed * 0.055f) * (0.9f + 0.1f * fresh)
        val acc = (5.5f + r.acceleration * 0.065f) * (0.8f + 0.2f * fresh) * footing
        val cut = (6.2f + r.agility * 0.055f) * footing
        /** His job from the plan, kept here so the live snap doesn't look it up every step. */
        var rusher = false
        var manKey: String? = null
        var zone: Pt? = null
        var deep = false
        var script: SampledPath? = null
        /** The man he's locked up with, and since when. */
        var lock: Body? = null
        var lockT = 0f
        var target: Body? = null
        /** Can't do anything useful until then: beaten by a block or a move, or on the ground after a missed tackle. */
        var out = 0f
        var noBlock = 0f
        var react = 0.2f
        var read = 0.4f
        var lag = 0.2f
        var helped = false
        var running = false
        var freeRunner = false
        var route: LiveRoute? = null
        var prog = 0f
        var onRoute = false
        var jamUntil = 0f
        var rate = 1f
        var bias = 0f
        var threat: Body? = null
        var lane = 0f
        /** Screens to a receiver: his neighbor blocks instead of running a route. */
        var crackFor = false
        /** The end left unblocked on an option: does he chase the back, or stay home for the quarterback? */
        var crashes = false
        var fooled = 0f
        /** Reached out of a block for the runner and missed: no second grab until then. */
        var armT = 0f
        val hx = FloatArray(MAX_STEPS + 2); val hy = FloatArray(MAX_STEPS + 2)

        fun limit(step: Int) {
            val dx = x - hx[step]; val dy = y - hy[step]; val l = sqrt(dx * dx + dy * dy)
            if (l > MAX_STEP) { x = hx[step] + dx / l * MAX_STEP; y = hy[step] + dy / l * MAX_STEP }
        }
        fun speed() = sqrt(vx * vx + vy * vy)
        fun dist(o: Body): Float { val a = x - o.x; val b = y - o.y; return sqrt(a * a + b * b) }
        fun dist(px: Float, py: Float): Float { val a = x - px; val b = y - py; return sqrt(a * a + b * b) }

        /** One step toward velocity ([wx], [wy]) as fast as his legs allow: speeding up fades near top speed, turning and stopping don't. */
        fun drive(wx: Float, wy: Float, boost: Float = 1f) {
            val sp = speed()
            val ex = wx - vx; val ey = wy - vy
            if (sp > 0.4f) {
                val hx = vx / sp; val hy = vy / sp
                var along = ex * hx + ey * hy
                var px = ex - along * hx; var py = ey - along * hy
                // Bending his path at speed he leans into it and keeps his feet; only a real cut makes him slow down.
                val want = sqrt(wx * wx + wy * wy)
                if (sp > 3f && wx * hx + wy * hy > want * 0.5f) along = want - sp
                val limF = acc * boost * max(0.1f, 1f - sp / (top * 1.04f)) * DT
                along = if (along > 0f) min(along, limF) else max(along, -cut * 1.15f * DT)
                val pl = sqrt(px * px + py * py)
                val limP = cut * DT
                if (pl > limP) { px *= limP / pl; py *= limP / pl }
                vx += along * hx + px; vy += along * hy + py
            } else {
                val l = sqrt(ex * ex + ey * ey)
                val lim = acc * boost * DT
                val k = if (l > lim) lim / l else 1f
                vx += ex * k; vy += ey * k
            }
            x += vx * DT; y += vy * DT
        }

        fun goTo(tx: Float, ty: Float, v: Float, arrive: Boolean = true, boost: Float = 1f) {
            val dx = tx - x; val dy = ty - y
            val d = sqrt(dx * dx + dy * dy)
            if (d < 0.05f) { drive(0f, 0f); return }
            val s = if (arrive) min(v, sqrt(2f * cut * 0.6f * d)) else v
            drive(dx / d * s, dy / d * s, boost)
        }

        /** Yards he can cover in [t] seconds from a standing start. */
        fun reach(t: Float): Float {
            if (t <= 0f) return 0f
            val ta = top / (acc * 0.62f)
            return if (t < ta) 0.31f * acc * t * t else top * (t - ta / 2f)
        }
    }

    // ---- state of the snap ----
    private lateinit var plan: SnapPlan
    private lateinit var o: Array<Body>
    private lateinit var d: Array<Body>
    private lateinit var everyone: Array<Body>
    private var step = 0
    private var t = 0f
    private var bx = 0f; private var by = -0.7f
    private val bhx = FloatArray(MAX_STEPS + 2); private val bhy = FloatArray(MAX_STEPS + 2)
    private var carrier: Body? = null
    private var dir = 1f
    private var tCarry = 0f
    private var aimAngle = 0f
    private var wrapped: Body? = null
    private var tWrap = 0f
    private var fallFor = 0f
    private var passThrown = false

    private fun chance(p: Float) = rng.nextFloat() < p
    private fun byO(k: String) = o.first { it.key == k }
    private fun byOOrNull(k: String?) = o.firstOrNull { it.key == k }
    private fun byD(k: String?) = d.firstOrNull { it.key == k }

    fun play(plan: SnapPlan, firstDownY: Float, record: Boolean): SnapOutcomeRaw {
        this.plan = plan
        val k = squeeze(plan.off, plan.def)
        o = Array(plan.off.size) { Body(plan.off[it], true, plan.freshness(plan.off[it]), k, plan.footing) }
        d = Array(plan.def.size) { Body(plan.def[it], false, plan.freshness(plan.def[it]), k, plan.footing) }
        for (b in o) b.script = plan.script[b.key]
        for (b in d) { b.rusher = b.key in plan.rushers; b.manKey = plan.man[b.key]; b.zone = plan.zones[b.key]; b.deep = b.key in plan.deepZones }
        everyone = o + d
        val e = plan.edge.coerceIn(-3f, 3f)
        for (b in d) {
            b.react = (0.2f + (100 - (b.r.awareness + b.r.zoneCoverage.coerceAtLeast(45)) / 2f) / 280f + rng.nextFloat() * 0.1f + e * 0.04f).coerceAtLeast(0.1f)
            val base = when (b.slot.label) { "DL" -> 0.15f; "LB" -> 0.67f; "S" -> 0.62f; else -> 0.85f }
            val call = when (plan.category) { DefCall.RUN_STUFF, DefCall.GOAL_LINE -> -0.16f; DefCall.PREVENT -> 0.35f; DefCall.TWO_DEEP -> 0.06f; DefCall.BLITZ -> 0.0f; else -> 0f }
            b.read = (base + call + (75 - b.r.awareness) / 160f + e * 0.09f + rng.nextFloat() * 0.15f).coerceAtLeast(0.1f)
            b.lag = (0.17f + (92 - b.r.manCoverage) / 300f + e * 0.045f + rng.nextFloat() * 0.06f).coerceIn(0.08f, 0.5f)
            // Near the goal line there's no grass behind him to protect: everybody sits on the short stuff and comes downhill.
            if (plan.goalY < 20f) { val k = 1f - (20f - plan.goalY) / 20f * 0.3f; b.react *= k; b.lag *= k; b.read *= k }
            b.lane = gauss(rng) * 0.5f
        }
        for (r in plan.routes) byOOrNull(r.slot.key)?.let { it.route = r; it.onRoute = true; it.bias = gauss(rng) }
        if (plan.screen) byOOrNull(plan.reads.firstOrNull())?.takeIf { it.slot.label == "WR" }?.let { r ->
            for (b in o) if (b !== r && b.route != null && b.slot.label != "RB" && b.x * r.x > 0f && abs(b.x - r.slot.start.x) < 11f) { b.onRoute = false; b.crackFor = true }
        }
        for (b in o) b.lane = gauss(rng)
        assignBlocks()

        var out: SnapOutcomeRaw? = null
        val qb = byO(Slots.QB)
        val passer = byO(plan.passer)
        passerBody = passer
        initReads(passer)
        t = 0f; step = 0
        while (out == null && step < MAX_STEPS - 30) {
            for (b in o) { b.hx[step] = b.x; b.hy[step] = b.y }
            for (b in d) { b.hx[step] = b.x; b.hy[step] = b.y }
            bhx[step] = bx; bhy[step] = by
            // Ball first, then everyone moves, then contact.
            out = advance(qb, passer)
            if (out == null && step == MAX_STEPS - 31) out = timeUp()
            if (out == null) {
                for (b in o) if (b !== carrier || wrapped != null) moveOffense(b, passer) else runWithBall(b)
                for (b in d) if (b !== carrier || wrapped != null) moveDefense(b, passer) else runWithBall(b)
                contact()
                bounds()
                // Nobody covers ground faster than a sprinter, however he's shoved or grabbed.
                for (b in o) b.limit(step)
                for (b in d) b.limit(step)
            }
            step++; t += DT
        }
        val res = out ?: dead(SnapEnd.INCOMPLETE, by)
        if (tThrow > 0f && !throwAway) onThrow?.invoke(Throw(tThrow, ly, sepAt, target?.route?.def?.name ?: "?", caught, pressured, plan.screen, res.y - ly))
        if (!record) return res.first(null)
        // A second of everybody pulling up after the whistle.
        val live = step
        val extra = 20
        for (k in 0 until extra) {
            for (b in o) { coast(b); b.hx[step] = b.x; b.hy[step] = b.y }
            for (b in d) { coast(b); b.hx[step] = b.x; b.hy[step] = b.y }
            loose()
            bhx[step] = bx; bhy[step] = by
            step++
        }
        val hl = if (res.carrier != null && res.end != SnapEnd.INTERCEPTED && res.end != SnapEnd.INCOMPLETE) res.carrier else res.target ?: res.carrier
        // Every other step, lined up so the whistle is ten frames from the end.
        val from = (step - 1) % 2
        fun track(b: Body): Track {
            val pts = ArrayList<Pt>(step / 2 + 2)
            if (from == 1) pts += Pt(b.hx[0], b.hy[0])
            var i = from
            while (i < step) { pts += Pt(b.hx[i], b.hy[i]); i += 2 }
            return Track(b.slot.label, b.offense, pts, b.offense && b.slot === hl)
        }
        val ball = ArrayList<Pt>(step / 2 + 2)
        if (from == 1) ball += Pt(bhx[0], bhy[0])
        var i = from
        while (i < step) { ball += Pt(bhx[i], bhy[i]); i += 2 }
        check(live <= step)
        return res.first(PlayAnim(0.1f, o.map(::track) + d.map(::track), ball, firstDownY))
    }

    private fun SnapOutcomeRaw.first(a: PlayAnim?) =
        SnapOutcomeRaw(end, y, touchdown, outOfBounds, seconds, carrier, target, cover, tackler, sacker, pressured, rusher, miss, airYards, returned, touchback, pitched, laddered, throwTime, a)

    // ---- the ball ----

    private lateinit var passerBody: Body
    private var hasBall: Body? = null
    private var ballMode = 0 // 0 held / scripted, 1 pitch or lateral in the air, 2 pass in the air, 3 dead
    private var fx = 0f; private var fy = 0f; private var lx = 0f; private var ly = 0f
    private var tAir0 = 0f; private var tAir1 = 0f
    private var pitchTo: Body? = null
    private var target: Body? = null
    private var throwAway = false
    private var tThrow = -1f
    private var pressured = false
    private var pressMan: Body? = null
    private var scrambling = false
    private var pitched = false
    private var laddered: Body? = null
    private var intY = 0f
    private var picker: Body? = null
    private var caught = false
    private var wantLadder = false
    private var loosex = 0f; private var loosey = 0f
    private var exchanged = false
    private var keepDecided = false
    private var qbKeeps = false

    private fun dead(end: SnapEnd, y: Float, td: Boolean = false, oob: Boolean = false, tackler: Body? = null, sacker: Body? = null, miss: PassMiss? = null, touchback: Boolean = false): SnapOutcomeRaw =
        SnapOutcomeRaw(
            end, y, td, oob, t, carrier?.takeIf { it.offense }?.slot ?: hasBall?.takeIf { it.offense && end != SnapEnd.INCOMPLETE }?.slot, target?.slot, cover?.slot,
            tackler?.takeIf { !it.offense }?.slot, sacker?.slot, pressured, pressMan?.slot, miss, if (tThrow >= 0f) ly else 0f,
            if (end == SnapEnd.INTERCEPTED) intY - y else 0f, touchback, pitched, laddered?.slot, tThrow.takeIf { it >= 0f }, null,
        ).let { if (end == SnapEnd.INTERCEPTED) SnapOutcomeRaw(end, intY, td, oob, t, null, it.target, picker?.slot, null, null, pressured, it.rusher, null, ly, intY - y, touchback, pitched, null, it.throwTime, null) else it }

    private var cover: Body? = null
    private var sepAt = 0f

    private fun reset() {
        carrier = null; dir = 1f; wrapped = null; passThrown = false; hasBall = null; ballMode = 0; pitchTo = null; target = null; throwAway = false
        tThrow = -1f; pressured = false; pressMan = null; scrambling = false; pitched = false; laddered = null; picker = null; caught = false
        wantLadder = false; exchanged = false; keepDecided = false; qbKeeps = false; cover = null; bx = 0f; by = -0.7f; aimAngle = 0f
        loosex = 0f; loosey = 0f
    }

    init { reset() }

    private fun take(b: Body) {
        hasBall = b; carrier = b; tCarry = t; ballMode = 0; bx = b.x; by = b.y
        b.lock?.let { it.lock = null }; b.lock = null; b.onRoute = false; b.out = 0f
        aimAngle = 0f
    }

    /** Moves the ball and settles anything that happens to it. Returns the result once the play is over. */
    private fun advance(qb: Body, passer: Body): SnapOutcomeRaw? {
        // The snap.
        if (t < 0.2f) { val f = t / 0.2f; bx = qb.x * f; by = -0.7f + (qb.y + 0.7f) * f; hasBall = qb; return null }
        if (plan.scriptBall != null && t < plan.tScript) { val p = plan.scriptBall!!(t); bx = p.x; by = p.y; hasBall = null; return null }
        if (plan.scriptBall != null && !exchanged) {
            exchanged = true
            if (plan.isPass) hasBall = passer else take(byO(plan.run!!.carrier))
        }
        if (plan.fumbleAt > 0f && t >= plan.fumbleAt) { hasBall = null; ballMode = 3; loosey = -2f; return dead(SnapEnd.INCOMPLETE, by) }
        val c = carrier
        if (c != null) {
            if (ballMode == 0) { bx = c.x; by = c.y }
            return carried(c)
        }
        when (ballMode) {
            0 -> {
                val h = hasBall ?: passer.also { hasBall = it }
                bx = h.x; by = h.y
                if (plan.isPass) return dropback(passer)
                return exchange(qb)
            }
            1 -> {
                val to = pitchTo!!
                val f = ((t - tAir0) / (tAir1 - tAir0)).coerceIn(0f, 1f)
                bx = fx + (to.x - fx) * f; by = fy + (to.y - fy) * f
                if (f >= 1f) take(to)
                return null
            }
            2 -> {
                val f = ((t - tAir0) / (tAir1 - tAir0)).coerceIn(0f, 1f)
                bx = fx + (lx - fx) * f; by = fy + (ly - fy) * f
                if (f >= 1f) return arrive()
                return null
            }
        }
        return null
    }

    private fun loose() {
        // After the whistle the ball stays with whoever has it, or skids to a stop.
        val c = carrier
        if (c != null) { bx = c.x; by = c.y; return }
        if (ballMode == 3) {
            bx += loosex * DT; by += loosey * DT; loosex *= 0.86f; loosey *= 0.86f
            by = min(by, plan.backY - 0.2f)
        } else hasBall?.let { bx = it.x; by = it.y }
    }

    /** Handoffs, tosses, keepers and option reads. */
    private fun exchange(qb: Body): SnapOutcomeRaw? {
        val run = plan.run ?: return null
        val back = byO(run.carrier)
        when (run.exchange) {
            Exchange.KEEP -> if (t >= (if (run.scheme == RunScheme.DRAW) 0.95f else 0.3f)) take(qb)
            Exchange.TOSS -> if (t >= 0.45f) { ballMode = 1; pitchTo = back; fx = qb.x; fy = qb.y; tAir0 = t; tAir1 = t + 0.15f + qb.dist(back) / 16f }
            Exchange.HANDOFF, Exchange.READ -> {
                val close = qb.dist(back) < 0.95f && t > (if (run.exchange == Exchange.READ) 0.65f else 0.45f)
                val tMax = if (run.scheme == RunScheme.DRAW) 1.9f else 1.3f
                if (run.exchange == Exchange.READ && !keepDecided && (close || t > tMax)) {
                    keepDecided = true
                    // He reads the man left unblocked: if he crashes on the back, pull it.
                    val key = readKey
                    val crash = key != null && key.crashes
                    val right = chance(0.62f + qb.r.decisions / 330f)
                    qbKeeps = if (right) crash else !crash
                    if (!crash && key != null) key.out = max(key.out, t + 0.3f + rng.nextFloat() * 0.35f) // he sat on the keep
                    if (qbKeeps) {
                        // The end who took the back keeps going after him for a beat before he sees it.
                        if (crash) key!!.fooled = t + 0.55f + rng.nextFloat() * 0.35f
                        take(qb); aimAngle = -sign(run.holeX) * 0.9f; return null }
                }
                if (close || t > tMax) take(back)
            }
            Exchange.PITCH -> {
                // Attack the edge; pitch when a defender commits to him, turn up if nobody does.
                val near = d.filter { it.lock == null && t >= it.out }.minByOrNull { it.dist(qb) }
                val s = sign(run.holeX)
                if (t > 0.6f && near != null && near.dist(qb) < 3.2f && pitchBack != null && (pitchBack!!.x - qb.x) * s > 1.5f && chance(0.7f)) {
                    ballMode = 1; pitchTo = pitchBack; pitched = true; fx = qb.x; fy = qb.y; tAir0 = t; tAir1 = t + 0.12f + qb.dist(pitchBack!!) / 15f
                } else if ((t > 0.9f && qb.x * s > abs(run.holeX) * 0.75f) || (near != null && near.dist(qb) < 1.4f)) take(qb)
            }
            Exchange.SCRIPT -> take(back)
        }
        return null
    }

    private var readKey: Body? = null
    /** The defenders who keep the edge on a wide run or an option: right side, left side. */
    private val force = arrayOfNulls<Body>(2)
    private var pitchBack: Body? = null

    // ---- the quarterback ----

    private var tSet = 0f
    private var readAt = 0
    private var hurrySince = -1f
    private var readSince = 0f
    private lateinit var order: List<Body>
    private var eyes: Body? = null

    private fun initReads(passer: Body) {
        order = plan.reads.mapNotNull { k -> o.firstOrNull { it.key == k && it.route != null && it !== passer } } +
            o.filter { it.route != null && it.key !in plan.reads && it !== passer }
        val drop = plan.passerPath
        // His feet are part of the read: one, three, five and seven step timing.
        val deep = drop?.let { passer.slot.start.y - it.pts.last().y } ?: 0f
        tSet = max(plan.tReady, max(drop?.let { it.duration * 0.92f } ?: 0.8f, if (passer.slot.start.y < -2.5f) 0.85f + deep * 0.4f else 0.5f + deep * 0.3f))
        readAt = 0; readSince = 0f; hurrySince = -1f; eyes = order.firstOrNull()
    }

    private fun predictX(r: Body, dt: Float): Float {
        val rt = r.route
        return if (r.onRoute && rt != null) rt.path.at(r.prog + max(0f, dt - max(0f, r.jamUntil - t)) * r.rate).x else (r.x + r.vx * min(dt, 1f)).coerceIn(-25.5f, 25.5f)
    }
    private fun predictY(r: Body, dt: Float): Float {
        val rt = r.route
        return if (r.onRoute && rt != null) rt.path.at(r.prog + max(0f, dt - max(0f, r.jamUntil - t)) * r.rate).y else min(r.y + r.vy * min(dt, 1f), plan.backY - 1f)
    }

    private var evx = 0f; private var evy = 0f; private var evAir = 0f

    /**
     * How open [r] will be when a ball thrown now gets there, in yards: the catch point against every defender who could
     * get to it (or to the throwing lane) in time. Leaves the catch point in [evx], [evy], [evAir].
     */
    private fun openness(q: Body, r: Body): Float {
        var air = airTime(q.dist(r), q.r.throwPower)
        repeat(2) { evx = predictX(r, air); evy = predictY(r, air); air = airTime(q.dist(evx, evy), q.r.throwPower) }
        evx = predictX(r, air); evy = predictY(r, air); evAir = air
        val dist = q.dist(evx, evy)
        if (abs(evx) > 25.2f || evy > plan.backY - 0.5f || dist > 42f + (q.r.throwPower - 60) * 0.45f) return -9f
        var best = 9f
        val ux = (evx - q.x) / dist; val uy = (evy - q.y) / dist
        for (b in d) {
            if (b.lock != null || t < b.out) continue
            val rd = 0.22f
            val px = b.x + b.vx * min(air, rd + 0.1f); val py = b.y + b.vy * min(air, rd + 0.1f)
            val dx = evx - px; val dy = evy - py
            val gap = sqrt(dx * dx + dy * dy) - b.reach(air - rd) * 0.8f
            if (gap < best) best = gap
            // Underneath man in the lane: only matters where the ball is low enough to reach.
            val along = (px - q.x) * ux + (py - q.y) * uy
            if (along > 1.5f && along < dist - 1f) {
                val off = abs((px - q.x) * uy - (py - q.y) * ux)
                val at = air * along / dist
                val height = if (dist < 14f) 0f else (dist - 14f) * 0.16f * (along / dist) * (1f - along / dist) * 4f
                val lane = off - b.reach(at - rd) * 0.6f + height
                if (lane + 0.4f < best) best = lane + 0.4f
            }
        }
        // A throw that leads him to the sideline leaves him nowhere to go with it.
        return best - max(0f, abs(evx) - 22.5f) * 0.7f
    }

    private fun dropback(q: Body): SnapOutcomeRaw? {
        // The rush: who's closest to getting home, in seconds.
        var tHit = 9f
        var near: Body? = null
        for (b in d) {
            if (t < b.out) continue
            val dist = b.dist(q)
            val sec = if (b.lock != null) (dist - 0.8f) / 1.6f + 0.25f else {
                val closing = ((q.x - b.x) * b.vx + (q.y - b.y) * b.vy) / max(dist, 0.1f)
                if (dist > 9f || (!b.rusher && dist > 4f)) continue
                (dist - 0.7f) / max(closing, 4f)
            }
            if (sec < tHit) { tHit = sec; near = b }
            if (dist < 0.95f && (b.lock == null || dist < 0.8f)) {
                pressured = true; pressMan = b
                return sackTry(q, b) ?: continue
            }
        }
        val feel = 0.42f + q.r.awareness / 450f
        val hurried = tHit < feel && t > 0.9f
        if (hurried && tHit < 0.38f && !plan.screen && near != null) { pressured = true; pressMan = near }
        if (t < plan.tReady) return null
        if (step % 2 != 0) return null
        if (order.isEmpty()) { if (hurried || t > tSet + 1.2f) return throwItAway(q); return null }

        if (plan.screen) {
            val r = order.first()
            eyes = r
            val due = max(tSet, r.route!!.tBreak)
            if (t >= due || hurried && t > due - 0.4f) {
                val open = openness(q, r)
                if (open > 0.1f || t > due + 0.5f) return if (open < -0.4f && chance(0.55f)) throwItAway(q) else launch(q, r)
            }
            return null
        }

        val dec = q.r.decisions
        val fuzz = 0.35f + (100 - dec) / 45f
        fun see(r: Body) = openness(q, r) + r.bias * fuzz + plan.preferred(r.slot) - plan.keyedOn(r.slot) - (if (r.key == plan.bracketed && plan.bracketer != null) DOUBLED else 0f)
        /** The longer the throw, the more daylight he wants before he lets it go in rhythm. */
        fun needFor(y: Float) = (if (y < 9f) QUICK_NEED else SEP_NEED) + max(0f, y - 9f) * DEEP_NEED + (if (y < 1f) 0.8f else 0f)
        val anticipate = dec / 600f
        val early = hurried && t < tSet
        if (!early && t < tSet - 0.05f) {
            // Quick hot throw: out as soon as he turns.
            val h = order.firstOrNull { it.key in plan.hot }
            if (h == null || t < h.route!!.tBreak - 0.1f || t < 0.85f) return null
            if (see(h) > 0.5f) return launch(q, h)
            return null
        }
        if (hurried) {
            // Feels it: best thing he can see right now, or run, or eat it.
            var b: Body? = null; var bs = -9f
            // With a man in his face he only finds who he's already looking at; the outlet takes another beat.
            if (hurrySince < 0f) hurrySince = t
            val scan = if (t - hurrySince > 0.6f - dec / 400f) order.size else readAt + 1
            for ((i, r) in order.withIndex()) {
                if (i >= scan && r.key !in plan.hot) break
                val late = r.route!!.tBreak - t
                if (late > 0.55f && r.route!!.def.depth >= 2) continue
                val s = see(r) - 0.02f * evy - (if (late > 0.2f) 0.6f else 0f)
                if (s > bs) { bs = s; b = r }
            }
            // Moving out of trouble is a decision he makes once per scare.
            if (bs > 0.75f && b != null && chance(0.05f + dec / 500f)) return launch(q, b)
            if (tHit < 0.3f && chance(0.4f)) {
                if (canRun(q)) { scramble(q); return null }
                if (bs > 0.0f && b != null && chance(0.75f)) return launch(q, b)
                if (chance(0.2f + dec / 500f) && t > 1.5f) return throwItAway(q)
            }
            return null
        }
        if (plan.oneRead) {
            val r = order.first()
            eyes = r
            if (t >= max(plan.tReady + 0.1f, r.route!!.tBreak - 0.2f)) { val s = see(r); if (s > 0.2f || t > plan.tReady + 1.4f) return if (s < -1.2f) throwItAway(q) else launch(q, r) }
            return null
        }
        val inPlan = plan.reads.size.coerceAtMost(order.size).coerceAtLeast(1)
        if (readAt < inPlan) {
            val r = order[readAt]
            eyes = r
            val due = r.route!!.tBreak - anticipate
            if (t >= due) {
                if (see(r) > needFor(if (r.route!!.def.depth <= 1) evy else max(evy, 9f))) return launch(q, r)
                if (t - max(readSince, due) > 0.42f) { readAt++; readSince = t }
            } else if (due - t > 0.6f && readAt + 1 < inPlan && order[readAt + 1].route!!.tBreak - anticipate <= t && see(order[readAt + 1]) > SEP_NEED + 1f) {
                return launch(q, order[readAt + 1])
            }
            return null
        }
        // Through his reads: anything open, and he gets less picky as time goes by.
        var b: Body? = null; var bs = -9f
        val since = t - readSince
        for (r in order) {
            if (r.route!!.tBreak - 0.3f > t) continue
            val s = see(r) - (if (evy < 3f) 0.25f else 0f) - max(0f, evy - 12f) * 0.09f
            if (s > bs) { bs = s; b = r }
        }
        eyes = b ?: eyes
        val need = SEP_NEED - 0.1f - since * 0.75f
        if (b != null && bs > max(need, -0.1f)) return launch(q, b)
        if (since > 0.7f && canRun(q) && chance(0.08f + (q.r.speed - 65) / 260f)) { scramble(q); return null }
        if (t > 4.6f) return if (bs > -0.6f && b != null && chance(0.4f)) launch(q, b) else throwItAway(q)
        return null
    }

    private fun canRun(q: Body): Boolean {
        if (plan.oneRead || q.r.speed < 58) return false
        // Is there grass in front of him? The nearest free defender ahead, against his speed.
        var room = 12f
        for (b in d) if (b.lock == null && t >= b.out && b.y > q.y + 1f && abs(b.x - q.x) < 6f) room = min(room, b.y - q.y)
        val spied = plan.spy != null
        return room > (if (spied) 9.5f else 7.5f) - (q.r.speed - 70) * 0.06f && chance((q.r.speed - 45) / 60f)
    }

    private fun scramble(q: Body) { scrambling = true; take(q) }

    private fun sackTry(q: Body, b: Body): SnapOutcomeRaw? {
        val p = (0.84f + (b.r.tackling - 70) / 300f - (q.r.elusiveness * 0.6f + q.r.strength * 0.4f - 60) / 220f - (if (b.lock != null) 0.12f else 0f)).coerceIn(0.5f, 0.96f)
        if (chance(p)) {
            carrier = q; hasBall = q; wrapped = b; tWrap = t; fallFor = 0.3f; sacked = b
            q.vx *= 0.4f; q.vy = min(q.vy, 0f) - 0.8f
            return null
        }
        b.lock?.let { it.lock = null }; b.lock = null
        b.out = t + 0.9f
        return null
    }

    private var sacked: Body? = null

    private fun throwItAway(q: Body): SnapOutcomeRaw? {
        throwAway = true
        val side = if (abs(q.x) > 3f) sign(q.x) else sign(eyes?.x ?: 1f).let { if (it == 0f) 1f else it }
        target = eyes ?: order.firstOrNull()
        fx = q.x; fy = q.y; lx = side * 28f; ly = min(max(3f, (eyes?.y ?: 5f)), plan.backY - 1f)
        tAir0 = t; tAir1 = t + airTime(q.dist(lx, ly), q.r.throwPower) + 0.1f
        tThrow = t; ballMode = 2; hasBall = null; passThrown = true
        return null
    }

    private fun launch(q: Body, r: Body): SnapOutcomeRaw? {
        openness(q, r)
        val dist = q.dist(evx, evy)
        val deep = evy >= 15f
        val rating = (if (deep) q.r.deepAccuracy else q.r.shortAccuracy) * q.fresh - plan.accuracyLoss(evy.toInt()) + plan.edge * 2.5f -
            (if (pressured) 9f else 0f) - (if (q.speed() > 3.5f) 5f else 0f)
        // Miss distance: grows with the length of the throw and shrinks with accuracy.
        val sigma = THROW_MISS * (0.16f + dist * 0.027f) * exp((74f - rating) / 34f)
        val ux = (evx - q.x) / max(dist, 0.1f); val uy = (evy - q.y) / max(dist, 0.1f)
        var long = gauss(rng) * sigma * 1.25f; var wide = gauss(rng) * sigma * 0.85f
        // A real miss goes wide of him at least as much as it goes long or short, so it looks like one.
        if (abs(long) > 1.2f && abs(wide) < abs(long)) { val h = long; long = wide * sign(h); wide = h }
        // Ball placement: away from the nearest man.
        val n = d.minByOrNull { it.dist(evx, evy) }!!
        val ax = evx - n.x; val ay = evy - n.y; val al = max(0.5f, sqrt(ax * ax + ay * ay))
        val lead = if (al < 4f) 0.3f else 0f
        lx = evx + ux * long - uy * wide + ax / al * lead
        ly = min(evy + uy * long + ux * wide + ay / al * lead, plan.backY + 2f)
        // A man who has sat down in his spot steps back to meet the ball instead of waiting on it.
        if (r.speed() < 2.4f && dist > 4f) { val back = min(1.7f, evAir * 2.6f); lx -= ux * back; ly -= uy * back }
        if (abs(long) + abs(wide) < 1.5f) lx = lx.coerceIn(-24.8f, 24.8f)
        fx = q.x; fy = q.y; tAir0 = t; tAir1 = t + airTime(q.dist(lx, ly), q.r.throwPower)
        tThrow = t; target = r; ballMode = 2; hasBall = null; passThrown = true; eyes = r
        ly = min(ly, plan.backY - 0.3f)
        return null
    }

    /** The ball gets there: whoever is close enough has a chance at it. */
    private fun arrive(): SnapOutcomeRaw? {
        val r = target
        if (r == null) { ballMode = 3; hasBall = null; loosex = 0f; loosey = 0f; return dead(SnapEnd.INCOMPLETE, 0f, miss = PassMiss.THROWN_AWAY) }
        var c: Body? = null; var cd = 99f
        for (b in d) { val x = b.dist(lx, ly); if (x < cd) { cd = x; c = b } }
        cover = c; sepAt = c?.dist(r) ?: 9f
        fun incomplete(m: PassMiss): SnapOutcomeRaw {
            ballMode = 3; hasBall = null
            val f = if (m == PassMiss.OFF_TARGET) 0.12f else 0.2f
            loosex = (lx - fx) / (tAir1 - tAir0) * f + (if (m == PassMiss.BROKEN_UP) gauss(rng) * 3f else 0f)
            loosey = (ly - fy) / (tAir1 - tAir0) * f
            return dead(SnapEnd.INCOMPLETE, 0f, miss = m)
        }
        if (throwAway) return incomplete(PassMiss.THROWN_AWAY)
        // How far he has to reach: to where it comes down, or to the ball as it goes by him if that's closer.
        val fl = max(0.5f, sqrt((lx - fx) * (lx - fx) + (ly - fy) * (ly - fy)))
        val past = ((r.x - fx) * (lx - fx) + (r.y - fy) * (ly - fy)) / fl
        val offLine = abs((r.x - fx) * (ly - fy) - (r.y - fy) * (lx - fx)) / fl
        val rd = r.dist(lx, ly).let { if (it < 2f && past in 0f..fl) min(it, offLine) else it }
        val inBounds = abs(lx) < HALF_WIDTH - 0.3f && ly < plan.backY - 0.25f
        // A defender in position to play it.
        if (c != null && cd < 1.15f && inBounds) {
            val close = (1.15f - cd) / 1.15f
            val ball = c.r.ballSkills * c.fresh
            val first = cd < rd - 0.15f
            val pInt = (if (first) 0.17f else 0.045f) * (0.35f + close) * exp((ball - 74f) / 38f) * (1f - plan.edge * 0.12f)
            if (chance(pInt)) return pick(c)
            val pBreak = (0.10f + 0.42f * close + (ball - r.r.catching * r.fresh) / 230f + (if (first) 0.14f else 0f)).coerceIn(0.03f, 0.8f)
            if (chance(pBreak)) return incomplete(PassMiss.BROKEN_UP)
        }
        if (!inBounds || rd > 1.5f) return incomplete(PassMiss.OFF_TARGET)
        val hands = max(r.r.catching, if (r.key == Slots.QB) 62 else 0)
        // Anything within a yard hits his hands; past that he has to lay out for it.
        val reachP = if (rd < 1f) 1f else 0.6f - (rd - 1f) * 0.8f
        if (!chance(reachP)) return incomplete(PassMiss.OFF_TARGET)
        val contested = if (cd < 1.8f) (1.8f - cd) * 0.16f else 0f
        val p = 0.963f + (hands * r.fresh - 74f) / 330f - contested - plan.catchLoss * 0.8f + plan.edge * 0.01f
        if (!chance(p)) return incomplete(PassMiss.DROPPED)
        caught = true
        take(r)
        // Reaching for it costs him some speed.
        val slow = 1f - 0.35f * (rd / 1.5f)
        r.vx *= slow; r.vy *= slow
        wantLadder = plan.ladder
        for (b in o) if (b !== r) b.onRoute = false
        return null
    }

    private fun pick(c: Body): SnapOutcomeRaw? {
        picker = c; intY = ly
        take(c)
        if (ly >= plan.goalY - 0.5f) return dead(SnapEnd.INTERCEPTED, ly, touchback = true)
        dir = -1f
        for (b in o) { b.onRoute = false; b.lock = null }
        for (b in d) b.lock = null
        return null
    }

    // ---- running with the ball ----

    private val angles = floatArrayOf(0f, 0.32f, -0.32f, 0.66f, -0.66f, 1.02f, -1.02f, 1.42f, -1.42f)

    /** What the play is if the man with the ball goes down now. */
    private fun endFor(c: Body) = when {
        !c.offense -> SnapEnd.INTERCEPTED
        sacked != null -> SnapEnd.SACK
        caught -> SnapEnd.COMPLETE
        scrambling -> if (c.y < -0.5f && wrapped != null) SnapEnd.SACK else SnapEnd.SCRAMBLE
        else -> SnapEnd.RUN
    }

    /** The recording is full (almost never): whoever has the ball is down where he is and keeps his yards. */
    private fun timeUp(): SnapOutcomeRaw {
        val c = carrier ?: return dead(SnapEnd.INCOMPLETE, by)
        val end = endFor(c)
        return dead(end, c.y, tackler = nearest(c), sacker = if (end == SnapEnd.SACK) nearest(c) else null)
    }

    private fun carried(c: Body): SnapOutcomeRaw? {
        val end = endFor(c)
        if (dir > 0f && c.y >= plan.goalY && sacked == null) return dead(end, plan.goalY, td = true)
        if (dir < 0f && c.y <= plan.goalY - 100f) return dead(end, plan.goalY - 100f, td = true)
        if (abs(c.x) >= HALF_WIDTH) {
            val by = nearest(c)?.takeIf { it.dist(c) < 1.6f }
            return dead(if (end == SnapEnd.SCRAMBLE && c.y < 0f) SnapEnd.SACK else end, c.y, oob = true, tackler = by, sacker = if (end == SnapEnd.SCRAMBLE && c.y < 0f) by ?: nearest(c) else null)
        }
        val w = wrapped
        if (w != null && t - tWrap >= fallFor) return dead(end, c.y, tackler = w, sacker = if (end == SnapEnd.SACK) w else null)
        if (wantLadder && t > tCarry + 0.4f) {
            wantLadder = false
            val mate = o.filter { it !== c && it.route != null && it.y < c.y + 1.5f || (it !== c && it.route != null && it.dist(c) < 6f) }.minByOrNull { it.dist(c) }
            if (mate != null && mate.dist(c) < 10f && wrapped == null) {
                if (chance(0.07f + (100 - c.r.awareness) / 1000f)) {
                    // The pitch hits the turf right there.
                    return dead(SnapEnd.LADDER_LOOSE, c.y).also { carrier = null; hasBall = null; ballMode = 3; loosex = 0f; loosey = -2f }
                }
                laddered = mate; carrier = null; ballMode = 1; pitchTo = mate; fx = c.x; fy = c.y; tAir0 = t; tAir1 = t + 0.15f + c.dist(mate) / 14f
            }
        }
        return null
    }

    private fun nearest(c: Body): Body? = (if (c.offense) d else o).minByOrNull { it.dist(c) }

    /** The ball carrier looks at the lanes in front of him and takes the best one, as well as he can see it. */
    private fun runWithBall(c: Body) {
        val foes = if (c.offense) d else o
        val pals = if (c.offense) o else d
        val since = t - tCarry
        val run = plan.run
        val behind = c.offense && !caught && !scrambling && c.y < 0.8f && run != null
        if (step % 3 == 0 || since < 0.06f) {
            val sp = c.speed()
            val v = max(sp, c.top * 0.55f)
            var best = -1e9f; var bestA = aimAngle
            val vision = if (c.offense) c.r.vision * c.fresh + plan.edge * 6f else 55f
            val blur = (105f - vision) / 100f * 0.75f
            // Getting north matters more the longer he's been at it: nobody dances behind the line for long.
            val north = 1.9f + (if (plan.screen && c.y < 2f) 1.5f else 0f) + (if (behind) min(since, 1.4f) * 2f else 0f)
            // He only gives himself up to the sideline when somebody is about to hit him.
            val alone = foes.none { it.lock == null && it.out <= t && it.dist(c) < 3.6f }
            for (a in angles) {
                val sx = sin(a); val sy = cos(a) * dir
                var s = cos(a) * north
                if (sp > 1.5f) s -= (1f - (c.vx * sx + c.vy * sy) / sp) * 1.1f * (sp / c.top)
                if (abs(a - aimAngle) < 0.1f) s += 0.4f
                for (k in 0..2) {
                    val tau = if (k == 0) 0.3f else if (k == 1) 0.7f else 1.25f
                    val w = if (k == 0) 1.9f else if (k == 1) 1.25f else 0.55f
                    val px = c.x + sx * v * tau; val py = c.y + sy * v * tau
                    for (f in foes) {
                        if (t < f.out || t < f.fooled) continue
                        val m = min(tau, 0.3f)
                        val dx = f.x + f.vx * m - px; val dy = f.y + f.vy * m - py
                        val locked = f.lock != null
                        val reach = if (locked) 0.1f else f.top * 0.72f * max(0f, tau - 0.2f)
                        val r2 = dx * dx + dy * dy
                        if (r2 > (reach + 4f) * (reach + 4f)) continue
                        val gap = sqrt(r2) - reach - 0.6f
                        s -= w * (if (locked) 0.5f else 1f) * (if (gap < 0f) 1f + min(-gap, 4f) * 0.12f else 1f / (1f + gap * gap * 1.6f))
                    }
                    if (k == 0) for (f in pals) if (f !== c && f.dist(px, py) < 0.8f) s -= 0.35f
                    val ex = abs(px) - (HALF_WIDTH - 0.8f)
                    if (ex > 0f) s -= if (plan.getOut && c.offense) (if (k == 0) -0.8f else 0f) else if (plan.stayIn && c.offense) 3.5f * w else (if (alone) 4f else 1.4f) * w
                }
                if (behind) {
                    val hx = (if (qbKeeps) -sign(run!!.holeX) * 6.5f else run!!.holeX) - c.x; val hy = 2.5f - c.y
                    val hl = max(0.3f, sqrt(hx * hx + hy * hy))
                    s += (hx * sx + hy * sy) / hl * 2.1f
                } else if (plan.getOut && c.offense && abs(c.x) > 12f) s += sx * sign(c.x) * 0.7f
                s += gauss(rng) * blur * 0.35f
                if (s > best) { best = s; bestA = a }
            }
            aimAngle = bestA
            // He knows where the sideline is and turns up before his momentum carries him out, unless he's cornered.
            val out = c.vx * sign(c.x)
            if (!plan.getOut && out > 0f && abs(c.x) + sp * (sp - abs(c.vy)) / c.cut * 1.35f + 1.2f > HALF_WIDTH && foes.none { it.lock == null && it.out <= t && it.dist(c) < 2.5f && (it.y - c.y) * dir > -1f })
                aimAngle = -sign(c.x) * 0.12f
        }
        // Patient behind the line, then he hits it.
        val pace = if (behind && run!!.scheme != RunScheme.OUTSIDE && c.y < -1.2f && !run.push) 0.95f else if (behind && c.y < -1.5f) 0.92f else 1f
        val turn = abs(aimAngle)
        val v = c.top * pace * (if (turn > 1.2f && !behind) 0.82f else 1f)
        c.drive(sin(aimAngle) * v, cos(aimAngle) * dir * v)
    }

    // ---- blocking ----

    private fun blockRating(b: Body, pass: Boolean) = (if (b.slot.label == "OL") (if (pass) b.r.passBlock else b.r.runBlock) else b.r.blocking) * b.fresh + plan.blockBonus +
        plan.edge * (if (pass) 5f else 7f)

    private fun beatRating(b: Body, pass: Boolean): Float =
        (if (pass) b.r.passRush * 0.75f + b.r.blockShedding * 0.25f else b.r.runStop * 0.6f + b.r.blockShedding * 0.4f) * b.fresh + plan.rushBonus - (if (b.key == plan.doubledRusher) 16f else 0f)

    private fun assignBlocks() {
        val routed = plan.routes.map { it.slot.key }.toSet()
        val line = o.filter { it.slot.label == "OL" }
        if (plan.isPass) {
            val blockers = o.filter { it.key !in routed && it.key != Slots.QB && it.key != plan.passer && it.slot.label != "OL" && it.key !in plan.script }.toMutableList()
            val rush = d.filter { it.rusher }.sortedBy { it.slot.start.y * 3f + abs(it.x) * 0.1f }
            val free = line.toMutableList()
            for (r in rush) {
                val m = free.minByOrNull { abs(it.x - r.x) + abs(it.y - r.y) * 0.2f }
                if (m != null && abs(m.x - r.x) < 5.5f) { m.target = r; free.remove(m) } else {
                    val b = blockers.minByOrNull { it.dist(r) }
                    if (b != null) { b.target = r; blockers.remove(b) } else r.freeRunner = true
                }
            }
            return
        }
        val run = plan.run!!
        val s = if (run.holeX == 0f) 1f else sign(run.holeX)
        if (run.exchange == Exchange.READ) readKey = d.filter { it.slot.label == "DL" && it.x * s < 0f }.maxByOrNull { abs(it.x) }
        // The speed option leaves the end man on the play side alone: he has to pick the quarterback or the pitch.
        if (run.exchange == Exchange.PITCH) readKey = d.filter { it.slot.label == "DL" && it.x * s > 0f }.maxByOrNull { abs(it.x) }
        if (run.exchange == Exchange.PITCH) pitchBack = byOOrNull(Slots.RB)?.takeIf { it.key != Slots.QB }
        readKey?.let { it.crashes = it.lane > 0f || plan.category == DefCall.RUN_STUFF || plan.category == DefCall.BLITZ }
        val front = d.filter { (it.slot.label == "DL" || it.slot.label == "LB" || (it.y < 7f && abs(it.x) < 9f)) && it !== readKey }.toMutableList()
        setForce(run)
        val gap = run.scheme == RunScheme.GAP
        val shift = if (gap) -s * 0.7f else s * 0.9f
        // Down linemen first, from the play side.
        val pull = line.filter { it.key in run.pullers }
        val rest = line.filter { it !in pull }.sortedByDescending { it.x * s }.toMutableList()
        val others = o.filter { it.slot.label == "TE" || it.slot.label == "FB" || (it.key == Slots.RB && run.carrier != Slots.RB && it !== pitchBack && run.exchange != Exchange.READ) }
            .filter { it.key != run.carrier && it.key !in plan.script }.toMutableList()
        for (dl in front.filter { it.y < 2.2f }.sortedByDescending { it.x * s }) {
            val pool = rest + others.filter { abs(it.x - dl.x) < 4.5f && it.slot.label == "TE" && it.key !in run.pullers }
            val m = pool.minByOrNull { abs(it.x + shift - dl.x) + abs(it.y - dl.y) * 0.1f + (if (it.slot.label == "TE") 0.4f else 0f) } ?: break
            if (abs(m.x - dl.x) > 5f) continue
            m.target = dl; rest.remove(m); others.remove(m); front.remove(dl)
        }
        // Leftover linemen climb to linebackers; pullers and lead backs take what shows at the hole.
        val aimX = run.holeX
        for (m in rest.sortedBy { abs(it.x - aimX) } + pull + others.sortedBy { if (it.slot.label == "FB") 0 else 1 }) {
            if (front.isEmpty()) break
            val lead = m in pull || m.slot.label == "FB" || m.key == Slots.RB
            val tg = front.minByOrNull { if (lead) abs(it.x - aimX) + it.y * 0.25f else abs(it.x - m.x - s * 1f) + it.y * 0.25f }!!
            m.target = tg; front.remove(tg)
        }
        val dbs = d.filter { it.slot.label == "CB" || it.slot.label == "S" }.filter { x -> o.none { it.target === x } }.toMutableList()
        for (w in o.filter { it.slot.label == "WR" && it.key != run.carrier && it.key !in plan.script }) {
            val tg = dbs.minByOrNull { it.dist(w) } ?: break
            w.target = tg; dbs.remove(tg)
        }
    }

    /**
     * Someone always owns the edge. On a wide run it's the widest linebacker or safety on that side, or the corner when
     * nobody else is out there; on an option read there's one on the side the quarterback would keep it to as well.
     */
    private fun setForce(run: RunPlan) {
        val option = run.exchange == Exchange.READ || run.exchange == Exchange.PITCH
        if (!option && abs(run.holeX) < 5f) return
        val play = if (run.holeX < 0f) 1 else 0
        for (side in 0..1) {
            if (side != play && run.exchange != Exchange.READ) continue
            val s = if (side == 0) 1f else -1f
            // In man coverage whoever has the back has the pitch.
            val pitchMan = if (run.exchange == Exchange.PITCH) d.firstOrNull { it.manKey == Slots.RB && it !== readKey && !it.rusher } else null
            force[side] = pitchMan ?: d.filter { (it.slot.label == "LB" || it.slot.label == "S") && it !== readKey && !it.rusher && it.x * s > 0f }.minByOrNull { abs(it.x * s - 9f) + max(0f, it.y - 6f) * 0.7f }
                ?: d.filter { it.slot.label == "CB" && it.x * s > 0f }.minByOrNull { abs(it.x) }
        }
    }

    /** Keep the runner inside: get to the edge ahead of the ball, stay outside it, and squeeze it back to the help. */
    private fun setEdge(b: Body, s: Float, x: Float, vx: Float) {
        b.goTo(s * max(4.5f, x * s + 1f + max(0f, vx * s) * 0.35f).coerceAtMost(24.5f), 1.8f, b.top * 0.9f)
    }

    /** What the edge man stays outside of: the ball, or on a speed option, the back waiting for the pitch. */
    private fun edgeX(s: Float): Float {
        val p = pitchBack ?: return ballX()
        return if (plan.run?.exchange == Exchange.PITCH) max(ballX() * s, p.x * s) * s else ballX()
    }

    /** Crack and replace: when the man with the edge is walled off inside, the corner on that side leaves his receiver and takes it. */
    private fun replaces(b: Body, c: Body): Boolean {
        if (b.slot.label != "CB" || c.x * b.x < 0f || c.y > 6f || abs(c.x) < 2.5f || b.dist(c) > 14f) return false
        val f = force[if (b.x > 0f) 0 else 1] ?: return false
        return f !== b && (f.lock != null || (c.x - f.x) * sign(b.x) > 1f)
    }

    private fun unlock(b: Body, beatenFor: Float) {
        val x = b.lock ?: return
        x.lock = null; b.lock = null
        val blocker = if (b.offense) b else x
        blocker.noBlock = t + 0.9f
        blocker.out = max(blocker.out, t + beatenFor)
    }

    private fun tryLock(b: Body, m: Body): Boolean {
        if (b.lock != null || m.lock != null || t < b.noBlock || t < b.out || t < m.out || m === carrier) return false
        if (b.dist(m) > 1.05f) return false
        // Fast flow is hard to reach: on a wide run a backer is often already past the lineman climbing to him.
        val run = plan.run
        val slipWide = if (run == null || abs(run.holeX) < 5f || run.scheme == RunScheme.GAP) (if (run != null && b.key in run.pullers) -0.08f else 0f)
        else if (run.exchange == Exchange.TOSS) 0.42f else if (run.exchange == Exchange.PITCH) 0.2f else 0.18f
        // In space a defender can slip a block before it ever lands. On a speed option the man with the pitch is running
        // away from the line, so a lineman climbing to him rarely gets there.
        if (m.slot.label != "DL" && m.speed() > 2.5f && chance(0.13f + slipWide + (if (m === force[0] || m === force[1]) (if (run?.exchange == Exchange.PITCH && b.slot.label == "OL") 0.55f else 0.25f) else 0f) + (beatRating(m, false) - blockRating(b, false)) / 200f)) { b.noBlock = t + 0.7f; b.out = t + 0.35f; return false }
        // A corner who sees the run coming to his side replaces the edge: he goes underneath the receiver's block.
        val c = carrier
        if (b.slot.label == "WR" && c != null && replaces(m, c) && chance(0.6f)) { b.noBlock = t + 0.8f; return false }
        b.lock = m; m.lock = b; b.lockT = t; m.lockT = t
        return true
    }

    /** Two men locked up: who moves whom, and whether the defender gets loose. */
    private fun grapple(b: Body, m: Body, q: Body) {
        // [b] is the blocker, [m] the defender; moved once per pair.
        val pass = plan.isPass && carrier == null
        val diff = blockRating(b, pass) - beatRating(m, pass)
        val dt = t - b.lockT
        var wx: Float; var wy: Float
        var haz: Float
        if (pass) {
            val edgeMan = abs(m.slot.start.x) > 4.2f
            val sx = if (edgeMan) sign(m.slot.start.x) * 1.3f else 0f
            val tx = q.x + sx - m.x; val ty = q.y - (if (edgeMan) 0.4f else 0f) - m.y
            val l = max(0.3f, sqrt(tx * tx + ty * ty))
            val power = (0.95f - diff / 45f).coerceIn(0.2f, 2.2f) * (if (b.helped) 0.55f else 1f)
            val v = if (edgeMan && dt < 0.9f) 2.9f - dt * 2f else power
            wx = tx / l * v; wy = ty / l * v
            // Edge men can't be driven straight back through the pocket: the tackle rides them wide.
            if (edgeMan) wx += sign(m.slot.start.x) * 0.35f
            haz = PASS_WIN * exp(-diff / 15f) * (if (dt < 0.4f) 0.3f else 1f + max(0f, dt - 1.6f) * 1.1f) * (if (b.helped) 0.45f else 1f)
            if (passThrown) haz = 0.5f
        } else {
            val run = plan.run
            val c = carrier
            val s = if (run == null) 0f else if (run.holeX == 0f) 1f else sign(run.holeX)
            val flow = when (run?.scheme) { RunScheme.OUTSIDE -> 2.1f; RunScheme.ZONE -> 0.9f; else -> 0.2f } * (if (dt < 1.1f) 1f else 0.4f)
            val ref = if (c != null && c.y > -2f) c.x else run?.holeX ?: 0f
            val side = if (abs(m.x - ref) < 0.15f) (if (m.x >= 0f) 1f else -1f) else sign(m.x - ref)
            val drv = (DRIVE + diff / 42f).coerceIn(-0.9f, 1.9f) + (if (run?.push == true) 0.4f else 0f)
            wx = s * flow + side * (0.45f + diff / 60f).coerceIn(0f, 1.1f); wy = drv * dir
            haz = RUN_SHED * exp(-diff / 26f) * (if (dt < 0.35f) 0.3f else 1f)
            if (c != null) {
                val cd = m.dist(c)
                if (cd < 3f) haz *= NEAR; if (m.slot.label == "LB") haz *= 1.6f
                if ((c.y - m.y) * dir > 1f || cd > 9f) haz = max(haz * 2f, 2.2f) // the ball is past him: he turns and runs, and the block is over
                // Outflanked on a wide run, he can run over the top of the block instead of fighting through it.
                if (abs(c.x) > 4f && (c.x - m.x) * sign(c.x) > 0.8f) haz *= if (m.slot.label != "DL") (if (cd < 3f) 9f else 4f) else 1.7f
                // The man with the edge plays off the block when the ball gets to him: he's there to be the one who makes the runner stop.
                if ((m === force[0] || m === force[1]) && cd < 4.5f) haz = max(haz, 4f)
                if (replaces(m, c)) haz = max(haz, 6f)
                if (b.slot.label == "WR") haz *= if (cd < 8f && abs(c.x) > 5f) 30f else if (cd < 7f) 16f else 4f // a receiver can get in the way, but not for long once the ball is near
            }
        }
        // Ease into the push so nobody jerks.
        val k = 0.25f
        val vx = m.vx + (wx - m.vx) * k; val vy = m.vy + (wy - m.vy) * k
        m.vx = vx; m.vy = vy; m.x += vx * DT; m.y += vy * DT
        // The blocker stays between his man and what he's protecting.
        val gx: Float; val gy: Float
        if (pass) { val dx = q.x - m.x; val dy = q.y - m.y; val l = max(0.3f, sqrt(dx * dx + dy * dy)); gx = m.x + dx / l * 0.8f; gy = m.y + dy / l * 0.8f }
        else {
            val c = carrier
            val rx = (if (c != null && c.y > m.y - 6f) c.x else plan.run?.holeX ?: 0f) - m.x; val ry = -1.6f * dir
            val l = max(0.3f, sqrt(rx * rx + ry * ry)); gx = m.x + rx / l * 0.8f; gy = m.y + ry / l * 0.8f
        }
        val ox = b.x; val oy = b.y
        val dx = gx - b.x; val dy = gy - b.y; val dl = sqrt(dx * dx + dy * dy)
        val lim = 4.5f * DT
        val f = if (dl > lim) lim / dl else 1f
        b.x += dx * f; b.y += dy * f
        b.vx = (b.x - ox) / DT; b.vy = (b.y - oy) / DT
        if (chance(haz * DT)) { unlock(m, if (pass) 0.5f else 0.4f); if (!pass) m.out = t + 0.15f; if (pass) { m.vx *= 1.4f; m.vy *= 1.4f } }
    }

    // ---- offense ----

    private fun follow(b: Body, p: SampledPath, at: Float) {
        val nx = p.at(at); b.vx = (nx.x - b.x) / DT; b.vy = (nx.y - b.y) / DT; b.x = nx.x; b.y = nx.y
    }

    private fun moveOffense(b: Body, q: Body) {
        if (b === carrier) { dragged(b); return }
        b.script?.let { p -> if (t + DT <= p.validUntil && (t < plan.tScript || b.key != plan.run?.carrier)) { follow(b, p, t + DT); return } }
        val c = carrier
        if (c != null && !c.offense) { chase(b, c); return }
        b.lock?.let { m ->
            // A screen: the inside linemen hold their men a beat, then let them go and get out in front.
            if (plan.screen && c == null && b.slot.label == "OL" && b.key != Slots.LT && b.key != Slots.RT && t > 0.95f + b.lane * 0.2f) { m.lock = null; b.lock = null; b.noBlock = t + 0.6f }
            else { grapple(b, m, q); return }
        }
        if (t < b.out) { b.drive(b.vx * 0.5f, b.vy * 0.5f); return }
        if (b === pitchTo && ballMode == 1) { val s = plan.run?.holeX ?: 0f; b.drive(sign(if (s == 0f) b.vx else s) * b.top * 0.8f, if (laddered != null) b.top * 0.6f else 1f); return }
        if (b === target && ballMode == 2 && !throwAway) { toBall(b); return }
        if (plan.isPass) {
            if (b.crackFor && c == null) { screenBlock(b); return }
            if (b === q && c == null) { pocket(b); return }
            if (b.onRoute) { routeStep(b, q); return }
            if (c != null) { if (c === b) return; lead(b, c); return }
            if (b.key == Slots.QB) { b.drive(0f, 0f); return }
            if (passThrown || b.route != null) { lead(b, target ?: q); return }
            protect(b, q); return
        }
        runBlock(b, q)
    }

    /** The man with the ball once he's wrapped up: driven down along the way he was going. */
    private fun dragged(c: Body) {
        val w = wrapped ?: return
        val left = max(DT, fallFor - (t - tWrap))
        val k = max(0f, 1f - DT / left * 0.85f)
        c.vx *= k; c.vy *= k
        c.x += c.vx * DT; c.y += c.vy * DT
        val dx = w.x - c.x; val dy = w.y - c.y; val l = max(0.1f, sqrt(dx * dx + dy * dy))
        val want = 0.65f
        w.x += (c.x + dx / l * want - w.x) * 0.5f; w.y += (c.y + dy / l * want - w.y) * 0.5f
        w.vx = c.vx; w.vy = c.vy
    }

    private fun toBall(r: Body) {
        val left = tAir1 - t
        // He sees where it's really going a beat after it's thrown; until then he keeps running his route.
        if (r.onRoute && t - tThrow < 0.22f && left > 0.25f) { routeStep(r, passerBody); return }
        r.onRoute = false
        val tl = max(left, DT)
        val dx = lx - r.x; val dy = ly - r.y
        val need = sqrt(dx * dx + dy * dy) / tl
        val s = min(need, r.top * 1.03f)
        val l = max(0.05f, sqrt(dx * dx + dy * dy))
        r.drive(dx / l * s, dy / l * s, 1.25f)
    }

    private fun routeStep(b: Body, q: Body) {
        val rt = b.route!!
        if (scrambling || (passThrown && target !== b)) { b.onRoute = false; return }
        if (t < b.jamUntil) b.rate = 0.35f else {
            b.rate = 1f
            // Against zone a crosser throttles down when he comes into a hole instead of running into the next man.
            if (plan.man.isEmpty() && b.prog > rt.tBreak + 0.15f && !rt.settles && rt.def.depth in 1..2) {
                val ax = rt.path.at(b.prog + 0.7f); var tight = false
                for (f in d) if (f.lock == null && f.dist(ax.x, ax.y) < 2.6f) { tight = true; break }
                if (tight) b.rate = 0.62f
            }
        }
        b.prog += DT * b.rate
        follow(b, rt.path, b.prog)
        // Done with the route and nobody's thrown it: keep working to get open.
        if (b.prog > rt.tBreak + (if (rt.settles) 0.9f else 2.3f) && (rt.settles || b.speed() < 1.5f)) {
            var ax = 0f; var ay = 0f
            for (f in d) { val dd = f.dist(b); if (dd < 6f) { ax += (b.x - f.x) / (dd * dd + 0.3f); ay += (b.y - f.y) / (dd * dd + 0.3f) } }
            b.onRoute = false; b.bias *= 0.6f
            b.threat = null; b.running = true
            b.drive(ax * 3f, ay * 1.5f)
        }
    }

    /** The receivers next to a screen man go get the nearest corner or safety for him. */
    private fun screenBlock(b: Body) {
        val r = order.first()
        var f: Body? = null; var bs = 9f
        for (x in d) if (x.slot.label != "DL" && x.lock == null && t >= x.out && o.none { it !== b && it.crackFor && it.target === x }) {
            val s = x.dist(b) + x.dist(r) * 0.5f; if (s < bs + 6f) { bs = s - 6f; f = x }
        }
        b.target = f
        if (f == null || t < 0.45f) { b.goTo(b.x, b.slot.start.y + 1.5f, b.top * 0.6f); return }
        b.goTo(f.x + (r.x - f.x) * 0.15f, f.y - 0.5f, b.top * 0.75f)
        if (passThrown || b.y < 1f) tryLock(b, f)
    }

    /** Help the man with the ball: get in front of him and block the nearest threat. */
    private fun lead(b: Body, c: Body) {
        val ol = b.slot.label == "OL"
        if (carrier == null && b.route != null && !plan.screen) {
            if (scrambling || !passThrown) {
                // Scramble drill or route over: slide to open grass on the quarterback's side.
                var ax = (c.x - b.x) * 0.05f; var ay = 0f
                for (f in d) { val dd = f.dist(b); if (dd < 6f) { ax += (b.x - f.x) / (dd * dd + 0.4f) * 2f; ay += (b.y - f.y) / (dd * dd + 0.4f) } }
                if (abs(b.x) > 23f) ax -= sign(b.x); if (b.y > plan.backY - 2.5f) ay -= 1f
                val l = max(0.3f, sqrt(ax * ax + ay * ay)); b.drive(ax / l * b.top * 0.5f, ay / l * b.top * 0.4f)
                return
            }
            // Someone else is getting the ball: turn toward it.
            b.goTo(lx + sign(b.x - lx) * 4f, ly + 2f, b.top * 0.6f); return
        }
        var best: Body? = null; var bs = 1e9f
        for (f in d) {
            if (f.lock != null || t < f.out) continue
            if (plan.screen && ol && (f.slot.label == "DL" || f.y < -2f)) continue // already let go: the job is out in front
            val s = f.dist(b) + f.dist(c) * 0.7f + (if ((f.y - c.y) < -1f) 6f else 0f) + (if (o.any { it !== b && it.target === f && it.lock == null && it.dist(f) < b.dist(f) }) 3f else 0f)
            if (s < bs) { bs = s; best = f }
        }
        b.target = best
        val f = best
        if (f != null && (f.dist(b) < 12f || ol)) {
            // Cut him off between his man and the ball.
            val mx = f.x + (c.x - f.x) * 0.25f; val my = f.y + (c.y - f.y) * 0.25f
            b.goTo(mx, my, b.top * (if (ol && f.dist(b) > 9f) 0.6f else 0.88f), arrive = false)
            if (carrier === c && (f.y - b.y) * dir > -0.3f) tryLock(b, f)
        } else b.goTo(if (plan.screen) c.x + sign(c.x) * 1.5f + b.lane else c.x, if (plan.screen) max(c.y + 5f, 1.5f) else c.y + 5f, b.top * (if (ol && !plan.screen) 0.5f else 0.7f))
    }

    private fun pocket(q: Body) {
        val p = plan.passerPath
        if (p != null && t < tSet) { follow(q, p, t + DT); return }
        // Slide away from the heat, stay in the pocket, keep the eyes down the field.
        var ax = 0f; var ay = 0f
        for (f in d) {
            val dd = f.dist(q)
            if (dd < 4.2f && t >= f.out) { val w = (4.2f - dd) / 4.2f * (if (f.lock == null) 1.6f else 0.8f); ax += (q.x - f.x) / dd * w; ay += (q.y - f.y) / dd * w }
        }
        if (q.y > -4.5f) ay -= 0.8f
        val l = sqrt(ax * ax + ay * ay)
        val sp = min(l * 3.4f, 3.6f + (q.r.agility - 60) * 0.03f)
        if (l > 0.08f) q.drive(ax / l * sp, ay / l * sp) else q.drive(0f, 0f)
    }

    private fun protect(b: Body, q: Body) {
        val ol = b.slot.label == "OL"
        if (plan.screen && ol && b.key != Slots.LT && b.key != Slots.RT && t > 0.95f) {
            val r = order.firstOrNull() ?: return
            lead(b, r); return
        }
        var m = b.target
        if (m == null || (m.lock != null && m.lock !== b)) {
            // Nobody to block: look for a free man coming, else help inside.
            m = null; var bd = 5f
            for (f in d) if (f.rusher && f.lock == null && t >= f.out) { val dd = f.dist(b); if (dd < bd && f.y > q.y - 1f) { bd = dd; m = f } }
            if (m == null) {
                var h: Body? = null; bd = 3.6f
                for (f in o) if (f.lock != null && f !== b) { val dd = f.dist(b); if (dd < bd) { bd = dd; h = f } }
                if (h != null) { b.goTo(h.lock!!.x + (b.x - h.lock!!.x) * 0.3f, h.y - 0.1f, 2.6f); if (bd < 2.1f && ol) h.helped = true }
                else b.goTo(b.slot.start.x * 0.95f, max(q.y + 3f, b.slot.start.y - 1.8f), 2.5f)
                return
            }
        }
        // Set back and stay square between the rusher and the quarterback.
        val f = m
        val dx = q.x - f.x; val dy = q.y - f.y; val l = max(0.5f, sqrt(dx * dx + dy * dy))
        val cushion = min(2.2f, f.dist(b) * 0.6f)
        val tx = f.x + dx / l * cushion; val ty = min(f.y + dy / l * cushion, b.slot.start.y - 0.25f)
        val back = if (ol) 3.6f + b.r.agility * 0.012f else b.top * 0.7f
        b.goTo(tx, if (ol) max(ty, -5f) else ty, back)
        tryLock(b, f)
    }

    private fun runBlock(b: Body, q: Body) {
        val run = plan.run!!
        val s = if (run.holeX == 0f) 1f else sign(run.holeX)
        val c = carrier
        if (b === pitchBack && c == null) { 
            // Four yards outside the quarterback and a yard and a half behind him, all the way out.
            b.goTo(run.holeX * 1.6f, min(b.slot.start.y - 0.8f, -4.5f), if ((b.x - q.x) * s > 4.5f) max(3f, q.speed()) else b.top * 0.95f, arrive = false); return
         }
        if (b.key == run.carrier && b.key != Slots.QB && c == null) {
            // To the mesh.
            val dr = run.scheme == RunScheme.DRAW
            if (dr && t < 0.75f) { b.drive(0f, 0f); return }
            if (run.exchange == Exchange.TOSS) { b.goTo(run.holeX, b.slot.start.y + 1.5f, b.top * 0.85f, arrive = false); return }
            // Beside the quarterback in the gun he waits a beat, then runs across his face to take it on the move.
            if (abs(b.slot.start.y - q.slot.start.y) < 1.8f) {
                val x = q.x - b.slot.start.x.let { sign(if (it == 0f) -s else it) } * 1.2f
                if (t < 0.32f) return
                b.goTo(x, q.y + 1f, b.top * 0.7f, arrive = false); return
            }
            if (t < 0.12f) return
            b.goTo(q.x + s * 0.2f, q.y + 0.1f, b.top * (if (dr) 0.5f else 0.62f), arrive = false); return
        }
        if (b === q) {
            val back = byO(run.carrier)
            when {
                c != null && c !== b -> { // carry out the fake
                    b.goTo(b.slot.start.x - s * 5f, b.slot.start.y - 1f, b.top * 0.55f); return
                }
                run.exchange == Exchange.PITCH -> {
                    // He waits for the pitch man to get out ahead of him, then attacks the edge.
                    val ahead = pitchBack?.let { (it.x - b.x) * s } ?: 9f
                    b.goTo(run.holeX, min(-1.6f, b.slot.start.y + 1.5f), b.top * (0.25f + ahead * 0.16f).coerceIn(0.2f, 0.8f), arrive = false)
                }
                run.exchange == Exchange.KEEP -> if (run.scheme == RunScheme.DRAW) b.goTo(0f, b.slot.start.y - 1.5f, b.top * 0.4f) else b.goTo(run.holeX, 0f, b.top * 0.6f)
                run.exchange == Exchange.TOSS -> b.goTo(s * 0.8f, b.slot.start.y - 0.8f, 3f)
                run.scheme == RunScheme.DRAW -> b.goTo(b.slot.start.x, b.slot.start.y - (if (b.slot.start.y > -2f) 3.6f else 0.8f), b.top * 0.5f)
                b.slot.start.y > -2f -> { // from under center he opens up and gets it to the back
                    val my = max(-4.2f, back.y + 1.2f)
                    b.goTo(s * 0.7f, my, b.top * 0.55f)
                }
                else -> b.goTo(b.slot.start.x + sign(back.slot.start.x) * 0.5f, b.slot.start.y + 0.2f, 1.6f)
            }
            return
        }
        // A decoy or draw-look route.
        if (b.onRoute && c == null && t < 1.4f) { b.prog += DT; follow(b, b.route!!.path, b.prog); return }
        b.onRoute = false
        if (run.scheme == RunScheme.DRAW && b.slot.label == "OL" && t < 0.7f) { b.goTo(b.slot.start.x, b.slot.start.y - 0.9f, 2.4f); b.target?.let { tryLock(b, it) }; return }
        val pulling = b.key in run.pullers && t < 1.5f && b.x * s < run.holeX * s - 0.6f
        if (pulling) { b.goTo(run.holeX + s * 0.4f, -1.9f, b.top * 0.86f, arrive = false, boost = 1.15f); if (abs(b.x - run.holeX) > 1.6f) return }
        var m = b.target
        if (m == null || (m.lock != null && m.lock !== b) || t < m.out) {
            m = null; var bs = 9f
            for (f in d) if (f.lock == null && t >= f.out && f !== readKey) {
                val s1 = f.dist(b) + (if ((f.y - b.y) < -1.5f) 4f else 0f) + (c?.let { f.dist(it) * 0.3f } ?: 0f)
                if (s1 < bs) { bs = s1; m = f }
            }
            b.target = m
        }
        val f = m
        if (f == null) { val lx = c?.x ?: run.holeX; b.goTo(lx, (c?.y ?: 0f) + 4f, b.top * 0.7f); return }
        // First step to the play, then fit between him and the ball. Meet him where he's going.
        val lookx = f.x + f.vx * 0.25f; val looky = f.y + f.vy * 0.25f
        val rx = (c?.x ?: run.holeX) - lookx; val ry = -2.2f; val l = max(0.5f, sqrt(rx * rx + ry * ry))
        val fit = if (b.slot.label == "WR") 1.1f else 0.55f
        val v = if (b.slot.label == "WR") b.top * 0.8f else b.top * 0.78f
        b.goTo(lookx + rx / l * fit, looky + ry / l * fit, v, arrive = b.slot.label == "WR")
        tryLock(b, f)
    }

    // ---- defense ----

    private fun moveDefense(b: Body, q: Body) {
        if (b === carrier) { dragged(b); return }
        if (b === wrapped) return
        if (b.lock != null) return // moved by his blocker's grapple
        val c = carrier
        val sd = if (b === force[0]) 1f else if (b === force[1]) -1f else 0f
        if (t < b.out) { val v = b.speed(); val k = max(0f, 1f - 6f * DT / max(v, 0.3f)); b.vx *= k; b.vy *= k; b.x += b.vx * DT; b.y += b.vy * DT; return }
        if (t < b.fooled) { val back = byO(plan.run!!.carrier); b.goTo(back.x, back.y, b.top * 0.8f, arrive = false); if (t + DT >= b.fooled) b.out = t + 0.3f; return }
        if (c != null && !c.offense) { if (c !== b) lead2(b, c); return }
        if (ballMode == 2) { onTheBall(b); return }
        if (c != null) {
            val since = t - tCarry
            val delay = if (plan.isPass) (if (caught) 0.05f else b.react * 0.8f) else 0f
            val sawRun = if (plan.isPass) since > delay else t > b.read
            if (sawRun) {
                if (sd != 0f && c.offense && c.y < 0.5f && c.x * sd > -3f && b.dist(c) > 5f && b.y > c.y) { setEdge(b, sd, c.x, c.vx); return }
                if (!plan.isPass && c.y < 0.3f && b.slot.label != "DL" && !b.rusher && b.y > 0.5f && b.dist(c) > (if (abs(c.x) > 5f) 7f else 2.2f)) fit(b, c) else chase(b, c)
                return
            }
        }
        if (!plan.isPass) {
            if (b.rusher || b.slot.label == "DL") {
                // Up the field into his gap until he finds the ball.
                if (b === readKey && plan.run!!.exchange == Exchange.PITCH) {
                    // Attack the quarterback, or string the play out and make him keep it.
                    val sd = sign(plan.run!!.holeX)
                    if (b.crashes) b.goTo(q.x + sd * 0.6f, q.y + 0.4f, b.top * (if (t < 0.9f) 0.55f else 0.75f), arrive = false)
                    else b.goTo(max(b.slot.start.x * sd, q.x * sd + 2.6f) * sd, -0.8f, b.top * 0.8f)
                    return
                }
                if (b === readKey) {
                    if (t > 0.35f) { if (b.crashes) b.goTo(ballX() * 0.7f, -1.6f, b.top * 0.75f, arrive = false) else b.goTo(b.slot.start.x, 0.2f, 2.5f) } else b.goTo(b.x, 0.2f, 3f)
                    return
                }
                b.goTo(b.slot.start.x * 0.92f, -1.4f, b.top * 0.7f, arrive = false); return
            }
            if (t > (if (sd != 0f && plan.run!!.exchange == Exchange.PITCH) min(b.read, 0.4f) else b.read)) { if (sd != 0f) setEdge(b, sd, edgeX(sd), 0f) else chaseBall(b); return }
            if (b.manKey != null && b.slot.label == "CB") { coverMan(b, q); return }
            b.goTo(b.slot.start.x, b.slot.start.y - (if (b.slot.label == "LB") 0.6f else 0f), 1.6f); return
        }
        if (b.rusher && b.key != plan.spy) { rush(b, q); return }
        // Sold on the run fake.
        if (plan.fake > 0f && b.slot.label != "DL") {
            val hold = 0.7f * plan.fake * (if (b.slot.label == "LB") 1f else if (b.slot.label == "S") (if (b.key in plan.biters) 1.5f else 0.6f) else 0.15f) * (0.75f + b.react)
            if (t > 0.25f && t < 0.25f + hold) {
                if (b.y > 1.5f) b.goTo(b.x + (q.x - b.x) * 0.2f, 0.5f, 3.4f, arrive = false) else b.drive(0f, 0f)
                return
            }
        }
        if (b.key == plan.spy) { spy(b, q); return }
        if (b.key == plan.bracketer) { byOOrNull(plan.bracketed)?.let { r -> overTop(b, r); return } }
        if (b.manKey != null) { coverMan(b, q); return }
        val z = b.zone
        if (z != null) { if (b.deep) deepZone(b, z) else underZone(b, z, q); return }
        // His man stayed in to block: hang in the middle and read the quarterback.
        spy(b, q)
    }

    private fun ballX(): Float = if (plan.scriptBall != null) bhx[max(0, step - (plan.ballLag / DT).toInt())] else bx

    private fun rush(b: Body, q: Body) {
        // A trick in the backfield looks like a run to him: he plays the ball flat down the line until it stops moving hands.
        if (plan.scriptBall != null && plan.fake > 0f && t < plan.tScript + 0.1f) {
            val lag = max(0, step - (0.25f / DT).toInt())
            b.goTo(bhx[lag] * 0.7f + b.x * 0.3f, max(bhy[lag], -2.4f), b.top * 0.7f, arrive = false); return
        }
        val edge = abs(b.slot.start.x) > 4.2f
        val s = sign(b.slot.start.x)
        val blocked = o.any { it.target === b && it.noBlock <= t && it.out <= t }
        if (edge && blocked && b.y > q.y + 2f) b.goTo(s * max(abs(q.x) + 2.4f, min(abs(b.slot.start.x), 6.2f)), q.y + 0.5f, b.top * 0.8f, arrive = false)
        else {
            // Walked-up linebackers and slot blitzers have to find their gap.
            b.goTo(q.x + q.vx * 0.15f, q.y + q.vy * 0.15f, b.top * 0.96f, arrive = false)
        }
        if (passThrown) b.drive(b.vx * 0.5f, b.vy * 0.5f)
    }

    private fun spy(b: Body, q: Body) {
        val run = q.y > -2.5f || scrambling
        if (run) b.goTo(q.x + q.vx * 0.4f, q.y + 0.5f, b.top) else b.goTo(q.x * 0.8f, max(4.5f, min(b.slot.start.y, 6.5f)), 3.2f)
    }

    /**
     * Man coverage. He sees the receiver as he was a beat ago and expects him to keep doing what he was doing, so a sharp
     * break leaves him a step or two behind. Playing off he backpedals and keeps his cushion until it's closed, then turns
     * and runs in the receiver's hip pocket.
     */
    private fun coverMan(b: Body, q: Body) {
        val r = byOOrNull(b.manKey) ?: return spy(b, q)
        if (r.route == null && !r.running && plan.isPass) { spy(b, q); return }
        val n = max(0, step - (b.lag / DT).toInt()); val n2 = max(0, n - 2)
        val vx = if (n > n2) (r.hx[n] - r.hx[n2]) / ((n - n2) * DT) else 0f
        val vy = if (n > n2) (r.hy[n] - r.hy[n2]) / ((n - n2) * DT) else 0f
        val px = r.hx[n] + vx * b.lag * 0.85f; val py = r.hy[n] + vy * b.lag * 0.85f
        // Press: get hands on him off the line.
        if (t < 0.4f && b.slot.start.y < 2.5f && b.dist(r) < 1.5f && r.jamUntil == 0f && r.y < 2f) {
            val win = 0.5f + (b.r.manCoverage * 0.6f + b.r.strength * 0.4f - r.r.release) / 90f
            r.jamUntil = t + (if (chance(win)) 0.3f + rng.nextFloat() * 0.35f else 0.12f)
        }
        val cushion = b.y - py
        if (!b.running && (cushion < 2.6f || b.slot.start.y < 3f || abs(vx) > abs(vy) + 1.5f || t > 3f)) b.running = true
        if (!b.running) {
            // Backpedal: slower than running, square to the receiver.
            val back = if (vy > 1f) min(b.top * 0.6f, vy * 0.85f) else 0.8f
            b.drive((px - b.x) * 1.5f, back); return
        }
        // Crossing traffic: a man defender has to go around bodies the receiver ran right past.
        var traffic = 1f
        for (x in o) if (x !== r && x.route != null && x.dist(b) < 1.3f) { traffic = 0.6f; break }
        val deepHelp = plan.deepZones.isNotEmpty()
        val inside = if (px > 0f) -1f else 1f
        // With help over the top he trails on the inside hip; alone he stays on top.
        val ox = inside * (if (b.key in plan.shaders) 1.7f else 0.75f); val oy = if (deepHelp) 0.1f else 0.9f
        var wx = vx + (px + ox - b.x) * 3.2f; var wy = vy + (py + oy - b.y) * 3.2f
        val l = sqrt(wx * wx + wy * wy)
        val lim = b.top * traffic
        if (l > lim) { wx *= lim / l; wy *= lim / l }
        b.drive(wx, wy)
    }

    private fun overTop(b: Body, r: Body) {
        val ty = max(r.y + 4f, min(b.slot.start.y, r.y + 9f))
        b.goTo(r.x * 0.93f, min(ty, plan.backY - 1f), b.top * (if (b.y - r.y < 6f) 1f else 0.65f))
    }

    private fun deepZone(b: Body, z: Pt) {
        if (t < 0.15f) return
        // The deepest man in his area, and whoever else is threatening it.
        var a: Body? = null; var ay = -99f; var sumx = 0f; var n = 0
        var deepest = 0f
        val width = if (plan.deepZones.size >= 4) 7.5f else if (plan.deepZones.size == 3) (if (abs(z.x) < 4f) 14f else 10f) else 13f
        for (r in o) {
            // Where he's headed counts as much as where he is: a post coming across is already this man's problem.
            val rx = r.x + r.vx * 0.7f
            if (r.route != null && r.y > 8f) deepest = max(deepest, r.y + max(0f, r.vy) * 0.7f)
            if (r.route == null || min(abs(r.x - z.x), abs(rx - z.x)) > width) continue
            if (r.y > ay) { ay = r.y; a = r }
            if (r.y > b.y - 10f && r.y > 6f) { sumx += rx; n++ }
        }
        val lockOn = plan.matchZone && a != null && t > 1.5f && a.y > 9f && abs(a.x + a.vx * 0.5f - z.x) < width * 0.9f
        if (a != null && lockOn) {
            val vy = max(a.vy, 0f)
            val gx = a.x + a.vx * 0.12f + (if (a.x > 0f) -0.6f else 0.6f); val gy = a.y + 1.6f
            b.running = true
            var wx = a.vx * 0.9f + (gx - b.x) * 2.6f; var wy = vy + (gy - b.y) * 2.6f
            val l = sqrt(wx * wx + wy * wy); if (l > b.top) { wx *= b.top / l; wy *= b.top / l }
            b.drive(wx, wy); return
        }
        val cushion = if (a == null) 9f else b.y - a.y - max(0f, a.vy - max(0f, b.vy)) * 0.8f
        var tx = z.x; var ty = z.y
        if (n > 0) { tx = z.x + (sumx / n - z.x) * 0.62f; if (n > 1) eyes?.let { tx += (it.x - tx).coerceIn(-7f, 7f) * 0.35f } }
        else if (eyes != null) tx += (eyes!!.x - z.x).coerceIn(-8f, 8f) * 0.35f
        // He plays the speed of the route, not just where it is now: a man running at him full tilt has him bailing early.
        val runBy = if (a == null) 0f else a.y + max(0f, a.vy) * 0.95f
        if (a != null) ty = max(z.y - 2f, runBy + (if (n > 1) 3.5f else 2.4f))
        // Nobody gets behind the last line, even on the other side of the field: he stays about as deep as the deepest route.
        ty = max(ty, deepest - 1f)
        ty = min(ty, plan.backY - 1.2f)
        // Pedal while the cushion is big, turn and run when it isn't.
        val v = if (cushion > 5f) b.top * 0.58f else b.top
        b.goTo(tx, ty, v)
    }

    private fun underZone(b: Body, z: Pt, q: Body) {
        if (t < 0.12f + b.react * 0.3f) return
        // Drop to his landmark with his eyes on the quarterback, then lean on the nearest route in his area.
        val plaster = t > PLASTER
        var a: Body? = null; var best = if (plaster) 14f else if (t > 1.2f) 10.5f else 8.5f // once the routes declare he stretches to whoever is left
        for (r in o) {
            if (r.route == null || r === q) continue
            val fx = r.x + r.vx * 0.3f; val fy = r.y + r.vy * 0.3f
            val dx = fx - z.x; val dy = fy - z.y
            var s = sqrt(dx * dx + dy * dy) * 0.65f + r.dist(b) * 0.35f + (if (fy < 1f) 2f else 0f)
            // Late in the down zone turns into "plaster": find the man nobody else has and go get him.
            if (plaster) for (f in d) if (f !== b && f.lock == null && f.dist(r) < min(4f, r.dist(b))) { s += 5f; break }
            if (s < best) { best = s; a = r }
        }
        var tx = z.x; var ty = z.y
        if (a != null) {
            // Somebody coming through his window gets walled off; he only covers grass while nobody's near.
            val k = if (plaster) 0.94f else if (a.dist(b) < 5.5f || plan.matchZone && t > 1.4f) 0.88f else 0.68f
            val n = max(0, step - (b.react / DT).toInt())
            val gx = a.hx[n] + a.vx * b.react * 0.6f; val gy = a.hy[n] + a.vy * b.react * 0.6f
            // Underneath and inside of him, in the throwing lane.
            tx += (gx + (if (gx > q.x) -0.7f else 0.7f) - tx) * k; ty += (min(gy - 0.4f, z.y + 6f) - ty) * k
        }
        eyes?.let { tx += (it.x - tx).coerceIn(-8f, 8f) * 0.1f }
        b.goTo(tx, min(ty, plan.backY - 1f), b.top * (if (plaster) 0.94f else 0.82f))
    }

    /** Ball's in the air: whoever can get there breaks on it, the rest rally to where the catch will be. */
    /** A screen needs grass behind the rush: near the goal line nobody is dropping deep, so everybody sees it right away. */
    private val screenSell get() = ((plan.goalY - 5f) / 15f).coerceIn(0f, 1f) * 2f - 1f

    private fun onTheBall(b: Body) {
        val left = tAir1 - t
        if (b.rusher && b.key != plan.spy) {
            // He was let through on purpose and finds out late.
            if (plan.screen && t - tThrow < b.react + 0.35f * screenSell) { b.drive(b.vx * 0.8f, b.vy * 0.8f); return }
            if (ly < 3f && !throwAway) b.goTo(lx, ly, b.top * 0.8f) else b.goTo(lx, ly, b.top * 0.55f)
            return
        }
        if (throwAway) { b.drive(b.vx * 0.6f, b.vy * 0.6f); return }
        if (t - tThrow < (if (b.deep) b.react * 0.7f else b.react) + (if (plan.screen) 0.2f * screenSell else 0f)) {
            val r = byOOrNull(b.manKey)
            if (r != null) coverMan(b, passerBody) else b.drive(b.vx, b.vy)
            return
        }
        val dist = b.dist(lx, ly)
        if (b.reach(left) + b.speed() * 0.5f * left > dist - 0.9f || dist < 4f) b.goTo(lx, ly, b.top, arrive = dist / max(left, 0.05f) < b.top * 0.6f, boost = 1.1f)
        else {
            // Too far to play the ball: get to where he'll be tackled.
            val rx = target?.vx ?: 0f; val ry = target?.vy ?: 0f
            b.goTo(lx + rx * 0.35f, ly + max(ry, 1f) * 0.45f, b.top, arrive = false)
        }
    }

    private fun chaseBall(b: Body) {
        // Run read before anyone's through the line: play the ball's track, inside out.
        val run = plan.run!!
        val lag = max(0, step - (plan.ballLag / DT).toInt())
        val lagx = bhx[lag]
        val seen = if (plan.scriptBall != null || run.exchange == Exchange.PITCH) lagx + (bhx[lag] - bhx[max(0, lag - 4)]) * 3f else if (carrier != null) carrier!!.x + carrier!!.vx * 0.3f else if (run.pullers.size == 2 && abs(run.holeX) < 5f) -run.holeX * 1.2f // counter: the first steps all go the wrong way
        else run.holeX * (if (run.exchange == Exchange.TOSS) 1f else 0.6f)
        val tx = seen + (b.x - seen) * 0.25f
        val deep = b.slot.label == "S" && b.slot.start.y > 9f
        b.goTo(tx, if (deep) 6f else 1.6f, b.top * (if (deep) 0.7f else 0.75f))
    }

    /**
     * The runner hasn't reached the line yet: linebackers and safeties flow with him and fill, they don't dive into the
     * backfield. Backers fit at the line in front of him, safeties and corners keep their depth and their leverage.
     */
    private fun fit(b: Body, c: Body) {
        val wide = abs(c.x) > 6f
        val lead = c.x + (c.vx * (if (b.slot.label == "LB") 0.55f else 0.7f)).coerceIn(-2.6f, 2.6f)
        val depth = when (b.slot.label) { "LB" -> if (wide) 1.2f else 3.2f; "S" -> if (b.slot.start.y > 9f) 7.5f else 4.5f; else -> 2.5f }
        val spread = (b.x - lead).coerceIn(-9f, 9f) * (if (b.slot.label == "LB" || wide) 0.3f else 0.5f)
        b.goTo(lead + spread + b.lane, depth, b.top * (if (wide) 0.85f else if (b.slot.label == "LB") 0.64f else 0.7f))
    }

    /** Pursuit: run to where he will be, keeping the right shoulder free, and come under control before the hit. */
    private fun chase(b: Body, c: Body) {
        if (b.offense) b.lock = null
        if (plan.scriptBall != null && plan.run != null && t < plan.tScript + plan.ballLag * 0.5f) { chaseBall(b); return }
        val dx = c.x - b.x; val dy = c.y - b.y
        val dist = sqrt(dx * dx + dy * dy)
        // Time to meet him: solve |d + v t| = s t.
        val s = b.top * (if ((b.y - c.y) * dir > 1f) 0.88f else 0.97f)
        val vv = c.vx * c.vx + c.vy * c.vy
        val dv = dx * c.vx + dy * c.vy
        val a = vv - s * s
        var tm = if (abs(a) < 0.5f) dist / s else {
            val disc = dv * dv - a * dist * dist
            if (disc < 0f) 1.8f else { val q1 = (-dv - sqrt(disc)) / a; val q2 = (-dv + sqrt(disc)) / a; if (q1 > 0f && (q2 < 0f || q1 < q2)) q1 else if (q2 > 0f) q2 else 1.8f }
        }
        tm = min(tm, 2.4f)
        val k = if (dist > 1.6f) 1f else 0.8f
        var ax = c.x + c.vx * tm * k; var ay = c.y + c.vy * tm * k
        if (dist > 4f) {
            // Everyone keeps his own lane so the runner can't cut back through empty grass.
            ax += (b.lane + (b.x - c.x).coerceIn(-5f, 5f) * 0.12f) * min(1f, dist / 9f)
            if (b.offense.not() && dir > 0f && b.y > c.y) ay = max(ay, c.y + 0.5f)
        }
        ax = ax.coerceIn(-26.4f, 26.4f)
        // Break down in front of him in the open field.
        val front = (b.y - c.y) * dir > 0.8f
        val v = if (front && dist < 4.5f && dist > 1.6f && abs(dx) < 1.6f && !plan.run.let { it?.push == true }) b.top * 0.74f else b.top
        b.goTo(ax, ay, v, arrive = false)
    }

    /** Interception: his teammates turn and run with him. */
    private fun lead2(b: Body, c: Body) { b.goTo(c.x + (b.x - c.x) * 0.6f, c.y - 3f, b.top * 0.75f) }

    // ---- contact ----

    private fun contact() {
        val c = carrier
        if (c != null && wrapped == null) tackles(c)
        else if (c != null && t - tWrap < fallFor) {
            // Help arrives and the pile stops moving.
            for (f in if (c.offense) d else o) if (f !== wrapped && f.lock == null && t >= f.out && f.dist(c) < 0.95f && !f.helped) { f.helped = true; c.vx *= 0.75f; c.vy *= 0.75f; if (fallFor - (t - tWrap) > 0.3f) fallFor -= 0.12f }
        }
        // Bodies take up space.
        val all = everyone
        for (i in all.indices) {
            val a = all[i]
            for (j in i + 1 until all.size) {
                val b = all[j]
                val dx = a.x - b.x; if (dx > 0.8f || dx < -0.8f) continue
                val dy = a.y - b.y; if (dy > 0.8f || dy < -0.8f) continue
                val r2 = dx * dx + dy * dy
                val need = if (a.lock === b) 0.72f else if (wrapped != null && (a === c || b === c)) 0.5f else 0.7f
                if (r2 >= need * need || r2 < 1e-6f) continue
                if ((a.onRoute || a === c) && (b.onRoute || b === c)) continue
                val r = sqrt(r2); val push = min((need - r) / r, 0.12f / r)
                val fa = if (a.onRoute || a === c) 0f else if (b.onRoute || b === c) 1f else 0.5f
                a.x += dx * push * fa; a.y += dy * push * fa; b.x -= dx * push * (1f - fa); b.y -= dy * push * (1f - fa)
            }
        }
    }

    private fun tackles(c: Body) {
        val foes = if (c.offense) d else o
        for (f in foes) {
            if (t < f.out || t < f.armT || t < f.fooled) continue
            val dist = f.dist(c)
            if (dist > (if (f.lock != null) 0.85f else TACKLE_REACH)) continue
            if (t - tCarry < 0.1f && c.offense && !caught) continue
            var help = 0
            for (g in foes) if (g !== f && t >= g.out && g.lock == null && g.dist(c) < 2.2f) help++
            val evade = if (c.offense) c.r.elusiveness * 0.5f + c.r.strength * 0.25f + c.r.speed * 0.25f else 68f
            val tkl = if (f.offense) 58f else f.r.tackling * f.fresh
            // Clean shots from the front or side; arm tackles from behind or through a block.
            val sp = c.speed()
            val chasing = (f.y - c.y) * dir < -0.4f
            var p = TACKLE + (tkl - evade * c.fresh) / 170f + help * 0.07f - (if (sp > 6.5f) (sp - 6.5f) * 0.02f else 0f) - (if (chasing) 0.06f else 0f) - plan.edge * 0.02f * dir
            // The last man back doesn't gamble: he gives a yard and makes sure.
            if (help == 0 && !chasing && f.lock == null && foes.none { it !== f && it.lock == null && (it.y - c.y) * dir > 1f }) p += 0.08f
            if (f.lock != null) p *= ARM / 0.8f
            if (plan.run?.push == true) p += 0.05f
            if (chance(p.coerceIn(0.12f, 0.97f))) {
                wrapped = f; tWrap = t
                f.lock?.let { it.lock = null }; f.lock = null
                val drive = (c.r.strength - f.r.strength) / 300f + (if (plan.run?.push == true) 0.12f else 0f)
                fallFor = (0.72f + rng.nextFloat() * 0.4f + drive).coerceIn(0.3f, 1.1f)
                // The hit takes some of his speed away at once, more if it's square.
                val square = if (chasing) 0.92f else if (sp > 1f && (f.y - c.y) * dir > 0.4f) 0.62f else 0.78f
                c.vx *= square; c.vy *= square
                if (c.offense && c.y * dir > -1f && c.vy < 1.2f) c.vy += 0.8f
                // Hit near the sideline by a man coming from inside, he's ridden out of bounds.
                if (abs(c.x) > 24.2f && abs(f.x) < abs(c.x) + 0.3f && !(plan.stayIn && c.offense)) c.vx += sign(c.x) * 3f
                return
            }
            // Missed: he slides off and the runner loses a step.
            if (f.lock != null) { f.armT = t + 0.6f; c.vx *= 0.9f; c.vy *= 0.9f; continue }
            f.out = t + 0.75f + rng.nextFloat() * 0.5f
            c.vx *= 0.8f; c.vy *= 0.8f
        }
    }

    private fun bounds() {
        val back = plan.backY - 0.35f
        for (b in o) {
            if (b !== carrier && abs(b.x) > 26.2f) { b.x = 26.2f * sign(b.x); b.vx = 0f }
            if (b.y > back) { b.y = back; b.vy = min(0f, b.vy) }
        }
        for (b in d) {
            if (b !== carrier && abs(b.x) > 26.2f) { b.x = 26.2f * sign(b.x); b.vx = 0f }
            if (b.y > back) { b.y = back; b.vy = min(0f, b.vy) }
        }
    }

    private fun coast(b: Body) {
        val down = wrapped != null && (b === carrier || b === wrapped)
        val v = b.speed()
        val k = if (down) 0.55f else if (b === carrier && abs(b.x) >= HALF_WIDTH) 0.6f else if (v < 0.05f) 0f else max(0f, 1f - 7.5f * DT / v)
        b.vx *= k; b.vy *= k; b.x += b.vx * DT; b.y += b.vy * DT
        if (abs(b.x) > 28f) { b.x = 28f * sign(b.x); b.vx = 0f }
        if (b !== carrier && abs(b.x) > 26.4f) { b.x = 26.4f * sign(b.x); b.vx = 0f }
        if (b.y > plan.backY - 0.35f) { b.y = plan.backY - 0.35f; b.vy = min(0f, b.vy) }
    }
}
