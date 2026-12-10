// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette

import android.content.ClipData
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import cool.gravitas.palette.media.*
import cool.gravitas.palette.sounds.*
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R as KeyboardR
import cool.gravitas.palette.keyboardmedia.MediaSelectorView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

private fun soundTone(seconds: Int): PcmSound {
    val bytes=ByteBuffer.allocate(16000*seconds*2).order(ByteOrder.LITTLE_ENDIAN)
    repeat(16000*seconds){bytes.putShort((sin(it*2*Math.PI*440/16000)*14000).toInt().toShort())}
    return PcmSound(16000,1,bytes.array())
}
private fun findSoundView(view: View, title: String): View? {
    fun match(current: View, description: Boolean): View? {
        if (if (description) current.contentDescription == title else current is TextView && current.text.toString() == title) return current
        if(current is ViewGroup) for(i in 0 until current.childCount) match(current.getChildAt(i),description)?.let{return it}
        return null
    }
    return match(view,true) ?: match(view,false)
}

@RunWith(AndroidJUnit4::class)
class SoundboardTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val device=UiDevice.getInstance(instrumentation)
    private fun waitFor(message:String, ready:()->Boolean){
        val end=SystemClock.uptimeMillis()+12000
        while(SystemClock.uptimeMillis()<end){if(ready())return;SystemClock.sleep(50)};fail(message)
    }
    private fun mainReady(ready:()->Boolean):Boolean {var result=false;instrumentation.runOnMainSync{result=runCatching(ready).getOrDefault(false)};return result}
    private fun click(scenario:ActivityScenario<MainActivity>,title:String){
        scenario.onActivity { activity -> val view=requireNotNull(findSoundView(activity.window.decorView,title));view.requestRectangleOnScreen(Rect(0,0,view.width,view.height),true) }
        device.waitForIdle();var x=0;var y=0
        scenario.onActivity{activity->val view=requireNotNull(findSoundView(activity.window.decorView,title));val p=IntArray(2);view.getLocationOnScreen(p);x=p[0]+view.width/2;y=p[1]+view.height/2}
        device.executeShellCommand("input tap $x $y")
    }
    private fun edge(right:Boolean){val y=device.displayHeight*45/100;device.executeShellCommand("input swipe ${if(right)device.displayWidth-2 else 1} $y ${device.displayWidth*(if(right)55 else 45)/100} $y 300")}

    @Test @SdkSuppress(minSdkVersion=34)
    fun importTrimPreviewRestoreRenameAndDeleteNeverReplayPlaybackOrSaving(){
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("cmd overlay enable-exclusive --category --user 0 com.android.internal.systemui.navbar.gestural")
        val repo=MediaRepository(context);val initial=repo.list().map{it.id}.toSet()
        val oldFolders=context.cacheDir.listFiles().orEmpty().map{it.name}.toSet()
        val source=repo.save(PaletteFeatures.sounds,"audio/wav",soundTone(8).wav(),"Import fixture",emptyList(),"Tests",8000)
        try {
            val uri=repo.uri(source)
            val intent=Intent(context,MainActivity::class.java).apply{action=Intent.ACTION_SEND;type="audio/wav";putExtra(Intent.EXTRA_STREAM,uri);clipData=ClipData.newRawUri("tone",uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)}
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                waitFor("Sound import did not open"){var found=false;scenario.onActivity{found=findSoundView(it.window.decorView,"Clip start")!=null};found}
                scenario.onActivity { activity ->
                    (findSoundView(activity.window.decorView,"Sound name") as EditText).setText("Tiny chime")
                    for((name,value)in listOf("Clip start" to 1000f,"Clip end" to 6000f)){
                        val slider=findSoundView(activity.window.decorView,name) as SeekBar
                        assertTrue(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply{putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}))
                    }
                }
                click(scenario,"Play selection")
                waitFor("Native preview did not start"){var playing=false;scenario.onActivity{playing=findSoundView(it.window.decorView,"Stop preview")?.isActivated==true};playing}
                edge(false)
                assertTrue(device.findObject(UiSelector().textMatches("(?i)Keep draft & go back")).waitForExists(5000))
                scenario.onActivity{assertFalse(findSoundView(it.window.decorView,"Play selection")?.isActivated?:true)}
                device.findObject(UiSelector().textMatches("(?i)Keep draft & go back")).click()
                edge(true)
                waitFor("Forward did not restore sound draft"){var ready=false;scenario.onActivity{ready=findSoundView(it.window.decorView,"Clip start")!=null};ready}
                scenario.recreate()
                scenario.onActivity{activity->
                    assertEquals(1000,(findSoundView(activity.window.decorView,"Clip start") as SeekBar).progress)
                    assertEquals(6000,(findSoundView(activity.window.decorView,"Clip end") as SeekBar).progress)
                    assertEquals("Tiny chime",(findSoundView(activity.window.decorView,"Sound name") as EditText).text.toString())
                    assertFalse(findSoundView(activity.window.decorView,"Play selection")!!.isActivated)
                }
                assertEquals(initial.size+1,repo.list().size)
                click(scenario,"Save sound")
                waitFor("Sound was not saved"){repo.list().any{it.name=="Tiny chime" && it.id !in initial}}
                val saved=repo.list().first{it.name=="Tiny chime" && it.id !in initial}
                assertEquals(5000L,saved.durationMs);assertEquals(5000L,PcmSound.fromWav(repo.file(saved).readBytes()).durationMs)
                val bytes=repo.file(saved).readBytes()
                waitFor("Sound detail did not open"){var ready=false;scenario.onActivity{ready=findSoundView(it.window.decorView,"Save sound details")!=null};ready}
                scenario.onActivity{activity->
                    (findSoundView(activity.window.decorView,"Sound name") as EditText).setText("Chime pop")
                    (findSoundView(activity.window.decorView,"Tags, separated by commas") as EditText).setText("bells, short")
                    (findSoundView(activity.window.decorView,"Collection") as EditText).setText("Reactions")
                }
                click(scenario,"Save sound details")
                waitFor("Details were not saved"){repo.find(saved.id)?.name=="Chime pop"}
                assertEquals(listOf("bells","short"),repo.find(saved.id)!!.tags);assertEquals("Reactions",repo.find(saved.id)!!.collection)
                assertArrayEquals(bytes,repo.file(saved).readBytes())
                click(scenario,"Add favorite");waitFor("Favorite not saved"){repo.find(saved.id)?.favorite==true}
                edge(false);edge(true)
                waitFor("Sound detail did not restore"){var ready=false;scenario.onActivity{ready=findSoundView(it.window.decorView,"Delete sound")!=null};ready}
                assertEquals(initial.size+2,repo.list().size)
                click(scenario,"Delete sound")
                assertTrue(device.findObject(UiSelector().textMatches("(?i)Delete")).waitForExists(5000));device.findObject(UiSelector().textMatches("(?i)Delete")).click()
                waitFor("Sound was not deleted"){repo.find(saved.id)==null}
                edge(true)
                assertEquals(initial.size+1,repo.list().size)
            }
        }finally{repo.list().filter{it.id !in initial}.forEach{repo.delete(it.id)};context.cacheDir.listFiles().orEmpty().filter{it.name.startsWith("sound-draft-")&&it.name !in oldFolders}.forEach{it.deleteRecursively()}}
    }

    @Test @SdkSuppress(minSdkVersion=34)
    fun keyboardSoundPreviewAndAudioDeliveryRespectEditorBoundaries(){
        val ime="cool.gravitas.palette/helium314.keyboard.latin.LatinIME"
        val oldIme=device.executeShellCommand("settings get secure default_input_method").trim()
        val oldHardware=device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        val repo=MediaRepository(context)
        val soundName="Air horn test ${java.util.UUID.randomUUID().toString().take(6)}"
        val item=repo.save(PaletteFeatures.sounds,"audio/wav",soundTone(20).wav(),soundName,listOf("horn"),"Tests",20000)
        val bitmap=android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888).apply{eraseColor(android.graphics.Color.MAGENTA)}
        val png=java.io.ByteArrayOutputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it);it.toByteArray()};bitmap.recycle()
        val sticker=repo.save(PaletteFeatures.stickers,"image/png",png,"Soundboard grid fixture",emptyList(),"Tests")
        fun root():View=KeyboardSwitcher.getInstance().wrapperView.rootView
        fun panel():MediaSelectorView=root().findViewById(KeyboardR.id.palette_media)
        fun toggle():View=root().findViewById(KeyboardR.id.palette_stickers_toggle)
        fun receiverEditorReady():Boolean {
            val field=KeyboardSwitcher::class.java.getDeclaredField("mLatinIME").apply{isAccessible=true}
            val service=field.get(KeyboardSwitcher.getInstance()) as android.inputmethodservice.InputMethodService
            return service.currentInputEditorInfo?.packageName=="cool.gravitas.palette.test" && service.isInputViewShown && toggle().isShown
        }
        fun tap(find:()->View){instrumentation.runOnMainSync{val view=find();view.requestRectangleOnScreen(Rect(0,0,view.width,view.height),true)};device.waitForIdle();var x=0;var y=0;instrumentation.runOnMainSync{val view=find();assertTrue("Invisible ${view.contentDescription} / ${(view as? TextView)?.text}",view.getGlobalVisibleRect(Rect()));val p=IntArray(2);view.getLocationOnScreen(p);x=p[0]+view.width/2;y=p[1]+view.height/2;println("Tap ${view.contentDescription} / ${(view as? TextView)?.text} at $x,$y")};device.executeShellCommand("input tap $x $y")}
        fun child(name:String)=requireNotNull(findSoundView(root(),name))
        fun receiver(extra:String=""){device.executeShellCommand("am start -f 0x10008000 -n cool.gravitas.palette.test/cool.gravitas.palette.testing.AudioReceiverActivity $extra")}
        try {
            device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("ime enable $ime");device.executeShellCommand("ime set $ime");device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
            assertNotEquals(context.applicationInfo.uid,context.packageManager.getApplicationInfo("cool.gravitas.palette.test",0).uid)
            receiver()
            assertTrue(device.findObject(UiSelector().description("Audio receiver text")).waitForExists(5000))
            device.findObject(UiSelector().description("Audio receiver text")).click()
            waitFor("Keyboard did not open for the receiver"){mainReady{receiverEditorReady()}}
            tap{toggle()}
            waitFor("Media panel did not open"){mainReady{panel().searching && child("Sounds").isShown}}
            waitFor("Sticker grid did not load before switching"){mainReady{child("Soundboard grid fixture").isShown}}
            device.waitForIdle()
            tap{child("Sounds")}
            waitFor("Sounds not loaded"){mainReady{child("Play sound $soundName").isShown}}
            tap{child("Play sound $soundName")}
            waitFor("IME native audio did not start"){mainReady{child("Stop sound $soundName").isActivated}}
            assertTrue(device.findObject(UiSelector().text("No audio received")).exists())
            assertEquals("",device.findObject(UiSelector().description("Audio receiver text")).text.let{if(it=="Receiver text")""else it})
            device.findObject(UiSelector().textMatches("(?i)Take audio focus")).click()
            waitFor("Focus loss must stop the preview without closing the panel"){mainReady{panel().searching && child("Play sound $soundName").isShown && !child("Play sound $soundName").isActivated}}
            device.findObject(UiSelector().textMatches("(?i)Release audio focus")).click()
            instrumentation.runOnMainSync{assertFalse(child("Play sound $soundName").isActivated)}
            tap{child("Play sound $soundName")}
            waitFor("Explicit replay did not start"){mainReady{child("Stop sound $soundName").isActivated}}
            tap{child("Stop sound $soundName")}
            tap{child("Insert sound $soundName")}
            assertTrue(device.findObject(UiSelector().text("Audio received 20000 ms with URI permission")).waitForExists(5000))
            tap{child("Stickers")}
            waitFor("Returning to the sticker grid failed"){mainReady{child("Soundboard grid fixture").isShown}}
            device.waitForIdle()
            tap{child("Sounds")}
            waitFor("Returning to sounds failed"){mainReady{child("Play sound $soundName").isShown}}
            receiver("--ez plain true")
            waitFor("New editor did not reset panel"){mainReady{toggle().isShown&&!panel().searching}}
            tap{toggle()};waitFor("Media panel did not reopen"){mainReady{panel().searching}};tap{child("Sounds")}
            waitFor("Unsupported field did not show sound list"){mainReady{child("Play sound $soundName").isShown}}
            instrumentation.runOnMainSync{assertFalse(child("Insert sound $soundName").isEnabled)}
            tap{child("Play sound $soundName")}
            waitFor("Local preview must work without audio attachment support"){mainReady{child("Stop sound $soundName").isActivated}}
            tap{toggle()};waitFor("Closing panel did not stop preview"){mainReady{!panel().searching}}
            assertTrue(device.findObject(UiSelector().text("No audio received")).exists())
            tap{toggle()}
            waitFor("Reopened panel must not replay audio"){mainReady{child("Play sound $soundName").isShown && !child("Play sound $soundName").isActivated}}
            tap{toggle()}
            waitFor("Preview foreground service must end after closing"){!device.executeShellCommand("dumpsys activity services cool.gravitas.palette").contains("PreviewGuardService")}
            receiver("--ez password true")
            waitFor("Password field must hide media"){mainReady{!toggle().isShown&&!panel().searching}}
        }finally{
            device.executeShellCommand("input keyevent 4");repo.delete(item.id);repo.delete(sticker.id)
            if(oldIme.isNotBlank()&&oldIme!="null")device.executeShellCommand("ime set $oldIme")
            if(oldHardware=="null")device.executeShellCommand("settings delete secure show_ime_with_hard_keyboard")else device.executeShellCommand("settings put secure show_ime_with_hard_keyboard $oldHardware")
        }
    }
}
