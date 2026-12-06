package data.hullmods.mobilesuit;

import com.fs.starfarer.api.Global;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** Raster-space field. The extra border allows even a wingtip at column zero to extend outward. */
public final class Moci_NZ666FieldShape {
    static final int PAD = 5;
    private static final Map<String,Moci_NZ666FieldShape> CACHE = new HashMap<>();
    final int width,height;
    private final int padding;
    private final float inverseSourceWidth, inverseSourceHeight;
    private final boolean[] mask;
    private int left,top,right,bottom;
    private int[] standoffSpans;

    static Moci_NZ666FieldShape load(String path) {
        return load(path,PAD);
    }

    public static Moci_NZ666FieldShape load(String path, int padding) {
        return CACHE.computeIfAbsent(padding+"|"+path, key -> {
            try (InputStream in=Global.getSettings().openStream(path)) {
                BufferedImage image=ImageIO.read(in);
                if(image==null)throw new IOException("Unreadable PNG");
                return new Moci_NZ666FieldShape(image,padding);
            } catch(IOException ex){throw new IllegalStateException("Cannot read sprite silhouette "+path,ex);}
        });
    }

    Moci_NZ666FieldShape(BufferedImage image) {
        this(image,PAD);
    }
    private Moci_NZ666FieldShape(BufferedImage image, int padding) {
        this.padding=padding;
        inverseSourceWidth=1f/image.getWidth();
        inverseSourceHeight=1f/image.getHeight();
        width=image.getWidth()+2*padding;
        height=image.getHeight()+2*padding;
        mask=new boolean[width*height];
        left=width;top=height;
        for(int y=0;y<image.getHeight();y++){
            int start=-1;
            for(int x=0;x<=image.getWidth();x++){
                boolean opaque=x<image.getWidth() && (image.getRGB(x,y)>>>24)!=0;
                if(opaque && start<0)start=x;
                if(opaque || start<0)continue;
                for(int dy=-padding;dy<=padding;dy++){
                    int extra=(int)Math.sqrt(padding*padding-dy*dy);
                    int row=(y+padding+dy)*width;
                    Arrays.fill(mask,row+start+padding-extra,row+x+padding+extra,true);
                }
                left=Math.min(left,start);right=Math.max(right,x+2*padding);
                top=Math.min(top,y);bottom=Math.max(bottom,y+2*padding+1);
                start=-1;
            }
        }
    }
    public float maxPixelSize(float spriteWidth, float spriteHeight) {
        return Math.max(spriteWidth * inverseSourceWidth, spriteHeight * inverseSourceHeight);
    }

    // Test the whole turning craft against the expanded mask in source-image pixels.
    public boolean overlapsDisc(float x, float y, float spriteWidth, float spriteHeight, float radius) {
        float sx=(width-2*padding)/spriteWidth, sy=(height-2*padding)/spriteHeight;
        float px=x*sx+padding, py=y*sy+padding, rx=radius*sx, ry=radius*sy;
        if (px+rx<left || px-rx>=right || py+ry<top || py-ry>=bottom) return false;
        int last=Math.min(bottom-1,(int)Math.floor(py+ry));
        for (int row=Math.max(top,(int)Math.floor(py-ry)); row<=last; row++) {
            float dy=Math.max(0,Math.max(row-py,py-row-1))/ry;
            float span=rx*(float)Math.sqrt(Math.max(0,1-dy*dy));
            int end=Math.min(right-1,(int)Math.floor(px+span));
            for (int col=Math.max(left,(int)Math.floor(px-span)); col<=end; col++)
                if (mask[row*width+col]) return true;
        }
        return false;
    }
    /** Extreme opaque texel in a given local direction. Offsetting its outward normal
     * gives the requested clearance even for an elongated or off-center hull. */
    public org.lwjgl.util.vector.Vector2f support(float nx,float ny,com.fs.starfarer.api.graphics.SpriteAPI sprite) {
        if (left>=right || top>=bottom) return null;
        float sx=sprite.getWidth()/(width-2*padding), sy=sprite.getHeight()/(height-2*padding);
        float cx=sprite.getCenterX()<0?sprite.getWidth()*.5f:sprite.getCenterX();
        float cy=sprite.getCenterY()<0?sprite.getHeight()*.5f:sprite.getCenterY();
        float best=Float.NEGATIVE_INFINITY, bx=0,by=0;
        for (int row=top;row<bottom;row++) {
            int col=nx>=0?right-1:left, step=nx>=0?-1:1;
            while (col>=left && col<right && !mask[row*width+col]) col+=step;
            if (col<left || col>=right) continue;
            float x=(col-padding+(nx>=0?1:0))*sx-cx;
            float y=sprite.getHeight()-(row-padding+(ny>=0?0:1))*sy-cy;
            float projection=x*nx+y*ny;
            if (projection>best) { best=projection; bx=x; by=y; }
        }
        return new org.lwjgl.util.vector.Vector2f(bx,by);
    }

    /**
     * Farthest point along a sprite-local ray touching the opaque mask expanded by
     * clearance in combat units. Disconnected parts and holes can produce multiple
     * crossings. NaN means this ray misses the expanded mask entirely.
     */
    public float standoffRadius(float nx, float ny, com.fs.starfarer.api.graphics.SpriteAPI sprite, float clearance) {
        if (sprite == null || left >= right || top >= bottom || !Float.isFinite(clearance) || clearance < 0)
            return Float.NaN;
        double length = Math.hypot(nx, ny);
        double w = sprite.getWidth(), h = sprite.getHeight();
        if (!(length > 0 && Double.isFinite(length) && w > 0 && h > 0 && Double.isFinite(w) && Double.isFinite(h)))
            return Float.NaN;
        double dx = nx / length, dy = ny / length;
        double sx = w / (width - 2 * padding), sy = h / (height - 2 * padding);
        double cx = sprite.getCenterX(), cy = sprite.getCenterY();
        if (cx < 0) cx = w * .5;
        if (cy < 0) cy = h * .5;

        if (standoffSpans == null) standoffSpans = collectOpaqueSpans();
        double radiusSquared = (double) clearance * clearance;
        double farthest = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < standoffSpans.length; i += 3) {
            int row = standoffSpans[i];
            double x0 = (standoffSpans[i + 1] - padding) * sx - cx;
            double x1 = (standoffSpans[i + 2] - padding) * sx - cx;
            double y1 = h - (row - padding) * sy - cy, y0 = y1 - sy;
            double farX = dx >= 0 ? x1 : x0, farY = dy >= 0 ? y1 : y0;
            if (farX * dx + farY * dy + clearance <= farthest) continue;

            // Each expanded horizontal span is a rounded rectangle. Its last
            // crossing is on an outward straight edge or one of its four corner arcs.
            if (dx != 0) {
                double t = (farX + Math.copySign(clearance, dx)) / dx;
                double y = t * dy;
                if (y >= y0 && y <= y1) farthest = Math.max(farthest, t);
            }
            if (dy != 0) {
                double t = (farY + Math.copySign(clearance, dy)) / dy;
                double x = t * dx;
                if (x >= x0 && x <= x1) farthest = Math.max(farthest, t);
            }
            farthest = Math.max(farthest, circleExit(x0, y0, dx, dy, radiusSquared));
            farthest = Math.max(farthest, circleExit(x0, y1, dx, dy, radiusSquared));
            farthest = Math.max(farthest, circleExit(x1, y0, dx, dy, radiusSquared));
            farthest = Math.max(farthest, circleExit(x1, y1, dx, dy, radiusSquared));
        }
        return farthest >= 0 ? (float) farthest : Float.NaN;
    }

    private static double circleExit(double x, double y, double dx, double dy, double radiusSquared) {
        double lateral = x * dy - y * dx;
        double discriminant = radiusSquared - lateral * lateral;
        return discriminant >= 0 ? x * dx + y * dy + Math.sqrt(discriminant) : Double.NEGATIVE_INFINITY;
    }

    // Reuse one set of raster spans across missile queries, regardless of sprite scale and center.
    private int[] collectOpaqueSpans() {
        int[] spans = new int[96];
        int count = 0;
        for (int row = top; row < bottom; row++) {
            int offset = row * width;
            int x = left;
            while (x < right) {
                while (x < right && !mask[offset + x]) x++;
                int start = x;
                while (x < right && mask[offset + x]) x++;
                if (x == start) break;
                if (count + 3 > spans.length) spans = Arrays.copyOf(spans, spans.length * 2);
                spans[count++] = row;
                spans[count++] = start;
                spans[count++] = x;
            }
        }
        return Arrays.copyOf(spans, count);
    }
    boolean inside(int x,int y){
        return x>=left && x<right && y>=top && y<bottom && mask[y*width+x];
    }

    // Traverse exactly the crossed pixels; the returned parameter is a fraction of the finite ray.
    float entry(float x,float y,float dx,float dy) {
        if(left>=right || top>=bottom)return Float.POSITIVE_INFINITY;
        float start=0,end=1;
        if(dx==0){if(x<left || x>=right)return Float.POSITIVE_INFINITY;}
        else {
            float a=(left-x)/dx,b=(right-x)/dx;
            start=Math.max(start,Math.min(a,b));end=Math.min(end,Math.max(a,b));
        }
        if(dy==0){if(y<top || y>=bottom)return Float.POSITIVE_INFINITY;}
        else {
            float a=(top-y)/dy,b=(bottom-y)/dy;
            start=Math.max(start,Math.min(a,b));end=Math.min(end,Math.max(a,b));
        }
        if(start>end)return Float.POSITIVE_INFINITY;
        int ix=Math.max(left,Math.min(right-1,(int)Math.floor(x+dx*start)));
        int iy=Math.max(top,Math.min(bottom-1,(int)Math.floor(y+dy*start)));
        int sx=Float.compare(dx,0),sy=Float.compare(dy,0);
        float stepX=dx==0?Float.POSITIVE_INFINITY:Math.abs(1/dx);
        float stepY=dy==0?Float.POSITIVE_INFINITY:Math.abs(1/dy);
        float tx=dx==0?Float.POSITIVE_INFINITY:(ix+(sx>0?1:0)-x)/dx;
        float ty=dy==0?Float.POSITIVE_INFINITY:(iy+(sy>0?1:0)-y)/dy;
        while(start<=end && ix>=left && ix<right && iy>=top && iy<bottom){
            if(inside(ix,iy))return start;
            float crossing=Math.min(tx,ty);
            if(!Float.isFinite(crossing))break;
            if(tx<=crossing){ix+=sx;tx+=stepX;}
            if(ty<=crossing){iy+=sy;ty+=stepY;}
            start=Math.max(start,crossing);
        }
        return Float.POSITIVE_INFINITY;
    }
    float incidence(float x,float y,float dx,float dy){
        int ix=(int)Math.floor(x),iy=(int)Math.floor(y),nx=0,ny=0;
        for(int j=-3;j<=3;j++)for(int i=-3;i<=3;i++){
            if(i*i+j*j<=9 && inside(ix+i,iy+j)){nx+=i;ny+=j;}
        }
        double scale=Math.hypot(nx,ny)*Math.hypot(dx,dy);
        return scale==0?1:(float)Math.min(1,Math.abs((dx*nx+dy*ny)/scale));
    }
}
