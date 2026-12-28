package com.pocketcoach.engine
import com.pocketcoach.engine.sim.*
import kotlin.random.Random
object Tmp { @JvmStatic fun main(a: Array<String>) {
  val o = SnapMeasure.team("texas", 100_000); val d = o.copyForSim(); val l = ArrayList<SnapEngine.Companion.Throw>(); SnapEngine.onThrow = { l += it }
  for (p in a[0].split(",")) for (dp in a[1].split(",")) { l.clear()
    val r = PlayResolver(Random(3))
    for (i in 0 until 400) r.resolve(PlayContext(o,d,OffenseCall(Playbook.off(p), i%2==0),Playbook.def(dp),40,1,10,0.0,withAnimation=false),DefLook.of(Playbook.def(dp).category, emptySet()))
    println("$p $dp"); for ((k,v) in l.groupBy{it.route}) if (v.size>15) println("   %-12s n=%d time %.2f air %.1f sep %.1f yac %.1f catch %.0f%%  times ".format(k,v.size,v.map{it.time}.average(),v.map{it.air}.average(),v.map{it.sep}.average(),v.filter{it.caught}.map{it.yac}.average(),v.count{it.caught}*100.0/v.size)+v.groupBy{"%.1f".format(it.time)}.mapValues{it.value.size}.toSortedMap()) } } }
