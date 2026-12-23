package wolf;

/** Local +Y faces the nose. Both hinges are immutable in their parent's coordinates. */
record WolfFingerJoints(double rootX, double rootY, double middleX, double middleY, double rootShare, double openCommand, double gestureCommand) {
    // Store the two centers and their orientations in the order root then tip.
    void solve(float[] out, double x, double y, double palmYaw, double tipYaw) {
        double relative = Math.IEEEremainder(tipYaw-palmYaw,360.0);
        boolean opening = relative/openCommand >= 0;
        if (opening) relative=openCommand*Math.min(1.0,relative/openCommand);
        double base = opening ? Math.copySign(Math.min(Math.abs(relative),Math.abs(gestureCommand)),relative)*rootShare
                              : relative/3.0;
        place(out,x,y,palmYaw,palmYaw+base,palmYaw+relative);
    }

    void place(float[] out, double x, double y, double palmYaw, double baseYaw, double tipYaw) {
        double a = Math.toRadians(palmYaw), b = Math.toRadians(baseYaw), c = Math.toRadians(tipYaw);
        double cb = Math.cos(b), sb = Math.sin(b);
        double dc = Math.cos(a)-cb, ds = Math.sin(a)-sb;
        double bx = x+dc*rootX-ds*rootY, by = y+ds*rootX+dc*rootY;
        dc = cb-Math.cos(c);
        ds = sb-Math.sin(c);
        out[0]=(float)bx; out[1]=(float)by; out[2]=(float)baseYaw;
        out[3]=(float)(bx+dc*middleX-ds*middleY);
        out[4]=(float)(by+ds*middleX+dc*middleY); out[5]=(float)tipYaw;
    }
}
