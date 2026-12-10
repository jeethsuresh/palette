// SPDX-License-Identifier: GPL-3.0-only
package cool.gravitas.palette.testing;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Separate UID, test APK only. Framework Java keeps it independent of the target APK runtime. */
public final class AudioReceiverActivity extends Activity {
    private AudioFocusRequest focus;
    private EditText editor;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(12,32,12,12);
        TextView status=new TextView(this); status.setText("No audio received"); status.setTextSize(16); root.addView(status);
        AudioManager audio=getSystemService(AudioManager.class);
        Button focusButton=new Button(this);focusButton.setText("Take audio focus");focusButton.setFocusable(false);focusButton.setFocusableInTouchMode(false);
        focusButton.setOnClickListener(v->{
            if(focus!=null){audio.abandonAudioFocusRequest(focus);focus=null;focusButton.setText("Take audio focus");}
            else {
                AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener(change->{}).build();
                if(audio.requestAudioFocus(request)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED){focus=request;focusButton.setText("Release audio focus");}
            }
        });root.addView(focusButton);
        editor=new EditText(this){
            @Override public InputConnection onCreateInputConnection(EditorInfo info){
                InputConnection base=super.onCreateInputConnection(info);if(base==null)return null;
                info.contentMimeTypes=getIntent().getBooleanExtra("plain",false)?new String[0]:new String[]{"audio/wav"};
                return new InputConnectionWrapper(base,false){
                    @Override public boolean commitContent(InputContentInfo content,int flags,Bundle opts){
                        boolean granted=false;
                        try {
                            if(!content.getDescription().hasMimeType("audio/wav"))return false;
                            if((flags&InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION)!=0){content.requestPermission();granted=true;}
                            if(!"audio/wav".equals(getContentResolver().getType(content.getContentUri())))throw new IllegalArgumentException("MIME mismatch");
                            byte[] header=new byte[44];
                            try(InputStream input=getContentResolver().openInputStream(content.getContentUri())){
                                if(input==null)return false;
                                int offset=0;while(offset<header.length){int n=input.read(header,offset,header.length-offset);if(n<=0)return false;offset+=n;}
                            }
                            if(!"RIFF".equals(new String(header,0,4,StandardCharsets.US_ASCII))||!"WAVE".equals(new String(header,8,4,StandardCharsets.US_ASCII)))return false;
                            ByteBuffer b=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
                            long duration=b.getInt(40)*1000L/b.getInt(28);
                            status.setText("Audio received "+duration+" ms with URI permission");return true;
                        }catch(Exception error){status.setText("Audio permission or format failure");return false;}
                        finally{if(granted)content.releasePermission();}
                    }
                };
            }
        };
        editor.setHint("Receiver text");editor.setContentDescription("Audio receiver text");editor.setSingleLine();
        if(getIntent().getBooleanExtra("password",false))editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(editor);setContentView(root);editor.requestFocus();
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus&&editor!=null)editor.post(()->getSystemService(InputMethodManager.class).showSoftInput(editor,InputMethodManager.SHOW_IMPLICIT));}
    @Override public void onDestroy(){if(focus!=null)getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);super.onDestroy();}
}
