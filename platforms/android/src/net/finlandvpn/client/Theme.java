package net.finlandvpn.client;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;

/** Decorative drawing only. Text, focus, hit targets and accessibility remain native views. */
final class Theme {
    static final int BG=Color.rgb(2,18,27),CYAN=Color.rgb(46,232,229),TEXT=Color.rgb(241,249,252),MUTED=Color.rgb(174,208,224);
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static Drawable card(Context c,boolean pill){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xdd06333d,0xe0041b27});
        d.setCornerRadius(dp(c,pill?56:18));d.setStroke(dp(c,1),0x9955c9d1);
        return new RippleDrawable(ColorStateList.valueOf(0x4449eff0),d,null);
    }
    static Drawable icon(Context c,String kind,int size){Icon d=new Icon(kind);d.setBounds(0,0,dp(c,size),dp(c,size));return d;}
    static final class Icon extends Drawable {
        final String kind;final Paint p=new Paint(3);
        Icon(String k){kind=k;}
        @Override public int getIntrinsicWidth(){return 48;}
        @Override public int getIntrinsicHeight(){return 48;}
        public void draw(Canvas canvas){
            canvas.save();Rect b=getBounds();canvas.translate(b.left,b.top);canvas.scale(b.width()/48f,b.height()/48f);
            p.setShader(null);p.setColor(TEXT);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            Path path=new Path();
            if(kind.equals("power")){canvas.drawArc(8,8,40,40,-48,276,false,p);canvas.drawLine(24,4,24,23,p);}
            else if(kind.equals("import")){canvas.drawLine(24,4,24,30,p);path.moveTo(15,22);path.lineTo(24,31);path.lineTo(33,22);canvas.drawPath(path,p);path.reset();path.moveTo(6,29);path.lineTo(6,41);path.lineTo(42,41);path.lineTo(42,29);canvas.drawPath(path,p);}
            else if(kind.equals("info")){canvas.drawCircle(24,24,19,p);canvas.drawLine(24,22,24,34,p);canvas.drawPoint(24,13,p);}
            else if(kind.equals("clock")){canvas.drawCircle(24,24,19,p);canvas.drawLine(24,10,24,24,p);canvas.drawLine(24,24,33,29,p);}
            else if(kind.equals("profile")){for(int y=0;y<3;y++){path.reset();path.moveTo(5,14+y*9);path.lineTo(24,4+y*9);path.lineTo(43,14+y*9);path.lineTo(24,24+y*9);path.close();canvas.drawPath(path,p);}}
            else if(kind.equals("routing")){canvas.drawCircle(24,9,6,p);canvas.drawCircle(8,38,6,p);canvas.drawCircle(40,38,6,p);canvas.drawLine(21,15,11,32,p);canvas.drawLine(27,15,37,32,p);}
            else if(kind.equals("settings")){for(int i=0;i<12;i++){double a=Math.PI*i/6;float r=i%2==0?23:19;float x=24+(float)Math.cos(a)*r,y=24+(float)Math.sin(a)*r;if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();canvas.drawPath(path,p);canvas.drawCircle(24,24,8,p);}
            else{path.moveTo(9,3);path.lineTo(31,3);path.lineTo(40,12);path.lineTo(40,45);path.lineTo(9,45);path.close();canvas.drawPath(path,p);for(int y=17;y<=35;y+=9)canvas.drawLine(16,y,33,y,p);}
            canvas.restore();
        }
        public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    static final class Logo extends Drawable {
        final Paint p=new Paint(3);
        public void draw(Canvas c){
            c.save();Rect b=getBounds();c.translate(b.left,b.top);c.scale(b.width()/80f,b.height()/80f);
            p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(0xff072832);c.drawRoundRect(1,1,79,79,16,16,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);p.setColor(0xff00c8cf);c.drawRoundRect(1,1,79,79,16,16,p);
            p.setStyle(Paint.Style.FILL);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setTextAlign(Paint.Align.CENTER);p.setTextSize(39);
            p.setShader(new LinearGradient(0,22,0,59,new int[]{Color.WHITE,0xffd2e5e8,0xff6c909a,0xfff4fcfc},new float[]{0,.45f,.52f,1},Shader.TileMode.CLAMP));
            c.drawText("NV",40,56,p);p.setShader(null);p.setColor(0xffed233d);p.setStrokeWidth(1.5f);c.drawLine(8,74,74,34,p);c.restore();
        }
        public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    static final class Background extends Drawable {
        final Bitmap art;final Paint p=new Paint(3);
        Background(Context c){art=BitmapFactory.decodeResource(c.getResources(),R.drawable.connection_art);}
        public void draw(Canvas c){
            Rect b=getBounds();float w=b.width(),h=b.height();c.drawColor(BG);
            // Display the original Windows artwork; crop at render time, not a screenshot UI.
            if(art!=null){Rect src=new Rect(900,0,art.getWidth(),art.getHeight());RectF dst=new RectF(0,h*.09f,w,h*.78f);c.drawBitmap(art,src,dst,p);}
            p.setShader(new LinearGradient(0,0,0,h,new int[]{0xff02121b,0x0002121b,0x3302121b,0xf502121b,0xff02121b},new float[]{0,.20f,.40f,.77f,1},Shader.TileMode.CLAMP));
            c.drawRect(b,p);p.setShader(null);
        }
        public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.OPAQUE;}
    }
    static final class PowerSurface extends Drawable {
        final Paint p=new Paint(3);boolean connected;
        public void draw(Canvas c){
            Rect b=getBounds();float w=b.width(),h=b.height(),in=h*.08f,r=h/2;
            p.setStyle(Paint.Style.STROKE);
            for(int i=7;i>=1;i--){p.setColor(Color.argb(8,0,255,242));p.setStrokeWidth(i*h*.022f);c.drawRoundRect(in,in,w-in,h-in,r,r,p);}
            p.setStyle(Paint.Style.FILL);p.setShader(new LinearGradient(0,0,0,h,new int[]{0xf018737a,0xf0032731,0xf0074550},null,Shader.TileMode.CLAMP));
            c.drawRoundRect(in,in,w-in,h-in,r,r,p);p.setShader(null);
            c.save();Path clip=new Path();clip.addRoundRect(new RectF(in,in,w-in,h-in),r,r,Path.Direction.CW);c.clipPath(clip);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);
            for(int i=0;i<3;i++){p.setColor(0x552ee8e5);Path wave=new Path();wave.moveTo(0,h*.9f);wave.cubicTo(w*.3f,h*(.5f+i*.09f),w*.55f,h*1.3f,w,h*.65f);c.drawPath(wave,p);}c.restore();
            p.setColor(connected?0xff8dffe5:0xff36fff9);p.setStrokeWidth(h*.025f);c.drawRoundRect(in,in,w-in,h-in,r,r,p);
        }
        public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
