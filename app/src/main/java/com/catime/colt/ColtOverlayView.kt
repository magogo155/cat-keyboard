package com.catime.colt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.os.SystemClock
import com.catime.cat.CatSkin
import com.catime.cat.KeyFeedbackType
import kotlin.math.*

/** Original cowboy gunslinger-inspired overlay with alternating shots. */
class ColtOverlayView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var header = 56f*d
    private var scale = 1f
    private var dark = false
    private var password = false
    private var lastSide = false
    private data class Shot(val x:Float,val y:Float,val start:Long,val side:Boolean)
    private val shots = ArrayList<Shot>()
    private val path = Path()
    fun setHeaderHeight(px:Float){header=px; invalidate()}
    fun setCatScale(v:Float){scale=v; invalidate()}
    fun setSkin(s:CatSkin){}
    fun getSkin():CatSkin=CatSkin.BLACK
    fun setDarkMode(v:Boolean){dark=v;invalidate()}
    fun setPasswordMode(v:Boolean){password=v; if(v) shots.clear();invalidate()}
    fun onKeyStrike(x:Float,y:Float,type:KeyFeedbackType){ if(password)return; lastSide=!lastSide; shots.add(Shot(x,y,SystemClock.uptimeMillis(),lastSide)); invalidate() }
    override fun onDraw(c:Canvas){ super.onDraw(c); val now=SystemClock.uptimeMillis(); val h=header.coerceAtMost(height.toFloat()); val cx=width*.81f; val cy=h*.52f; val s=scale*d
        // Colt-like cowboy silhouette, intentionally original artwork (not game assets).
        p.style=Paint.Style.FILL; p.color=Color.rgb(45,76,125); c.drawRoundRect(cx-20*s,cy-5*s,cx+20*s,cy+23*s,7*s,7*s,p)
        p.color=Color.rgb(170,55,48); path.reset(); path.moveTo(cx-23*s,cy-10*s);path.lineTo(cx,cy-20*s);path.lineTo(cx+23*s,cy-10*s);path.lineTo(cx+15*s,cy-5*s);path.lineTo(cx-15*s,cy-5*s);path.close();c.drawPath(path,p)
        p.color=Color.rgb(238,184,137); c.drawCircle(cx,cy-12*s,10*s,p)
        p.color=Color.rgb(150,45,38); c.drawRect(cx-10*s,cy-3*s,cx+10*s,cy+1*s,p)
        p.color=Color.rgb(45,35,30); c.drawRoundRect(cx-18*s,cy+20*s,cx-3*s,cy+36*s,3*s,3*s,p);c.drawRoundRect(cx+3*s,cy+20*s,cx+18*s,cy+36*s,3*s,3*s,p)
        p.color=Color.rgb(30,30,34); c.drawRoundRect(cx-25*s,cy-23*s,cx+25*s,cy-19*s,2*s,2*s,p)
        p.color=Color.rgb(190,190,195); c.drawRoundRect(cx-26*s,cy+1*s,cx-8*s,cy+5*s,2*s,2*s,p);c.drawRoundRect(cx+8*s,cy+1*s,cx+26*s,cy+5*s,2*s,2*s,p)
        val iterator=shots.iterator(); while(iterator.hasNext()){val a=iterator.next();val age=now-a.start;if(age>260){iterator.remove();continue}; val gunX=cx+(if(a.side)-21*s else 21*s); val gunY=cy+3*s; val t=(age/260f).coerceIn(0f,1f); val bx=gunX+(a.x-gunX)*t;val by=gunY+(a.y-gunY)*t; p.color=Color.rgb(255,210,65);p.strokeWidth=2.2f*d;c.drawLine(gunX,gunY,bx,by,p);if(t>.82f){p.strokeWidth=2*d;c.drawLine(bx-5*d,by,bx+5*d,by,p);c.drawLine(bx,by-5*d,bx,by+5*d,p)} }; if(shots.isNotEmpty()) postInvalidateOnAnimation()
    }
}
