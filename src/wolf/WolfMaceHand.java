package wolf;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** PSD wrist sockets, independent phalanges and the two painted wrap grips. */
final class WolfMaceHand {
    final int palm, thumb;
    private final int thumbFace;
    private final WolfArmJoint[] joints;
    private final int[] layers, forms, digits;
    private final float[] openAngle, closedAngle;
    private final float[][] weights;
    private final double[] x = new double[3], y = new double[3];
    private final float[] last = new float[3], from = new float[3];
    double pinX, pinY;

    WolfMaceHand(JSONObject hand) throws JSONException {
        palm = hand.getInt("palm");
        thumb = hand.getInt("thumb");
        thumbFace = hand.getInt("thumbFace");
        joints = WolfArmJoint.read(hand.getJSONArray("bindings"));
        JSONArray sockets = hand.getJSONArray("pins");
        for (int i=0; i<3; i++) {
            x[i] = sockets.getJSONArray(i).getDouble(0);
            y[i] = sockets.getJSONArray(i).getDouble(1);
        }
        JSONArray parts = hand.getJSONArray("layers");
        layers = new int[parts.length()];
        forms = new int[layers.length];
        for (int i=0; i<layers.length; i++) {
            layers[i] = parts.getJSONArray(i).getInt(0);
            forms[i] = parts.getJSONArray(i).getInt(1);
        }
        JSONArray track = hand.getJSONArray("weights");
        weights = new float[track.length()][3];
        for (int i=0; i<weights.length; i++)
            for (int j=0; j<3; j++) weights[i][j] = (float)track.getJSONArray(i).getDouble(j);
        JSONArray commands = hand.getJSONArray("commands");
        digits = new int[commands.length()];
        openAngle = new float[digits.length];
        closedAngle = new float[digits.length];
        for (int i=0; i<digits.length; i++) {
            JSONArray joint = commands.getJSONArray(i);
            digits[i] = joint.getInt(0);
            openAngle[i] = (float)joint.getDouble(1);
            closedAngle[i] = (float)joint.getDouble(2);
        }
    }

    void startFrom(WolfMaceHand previous) {
        System.arraycopy(previous.last, 0, from, 0, from.length);
    }

    void gesture(float[] pose, float open, boolean cable) {
        float yaw = pose[3*palm+2];
        for (int i=0; i<digits.length; i++) {
            int k = 3*digits[i]+2;
            float delay = .035f*(i/2) + .025f*(i%2);
            float u = Math.min(1f,Math.max(0f,(open-delay)/(1f-delay)));
            u *= u*(3f-2f*u);
            float start = cable ? yaw+closedAngle[i] : pose[k];
            pose[k] = start + u*(float)Math.IEEEremainder(yaw+openAngle[i]-start,360);
        }
        pose[3*thumbFace+2] = pose[3*thumb+2];
    }

    private float weight(int a, int b, int col, float t, float blend) {
        float value = weights[a][col] + t*(weights[b][col]-weights[a][col]);
        return from[col] + blend*(value-from[col]);
    }

    // Contact probes evaluate the same pin without disturbing the live handover.
    float prepare(float[] pose, float tick, float shaftAngle, float blend, float[] opacity) {
        int a = Math.min((int)tick,weights.length-1), b = Math.min(a+1,weights.length-1);
        float cross = weight(a,b,0,tick-a,blend);
        float cup = weight(a,b,1,tick-a,blend);
        float grip = weight(a,b,2,tick-a,blend);
        float articulated = Math.max(0f,1f-cross-cup);
        if (opacity!=null) {
            last[0] = cross;
            last[1] = cup;
            last[2] = grip;
            for (int i=0; i<layers.length; i++)
                opacity[layers[i]] = forms[i]==0 ? articulated : forms[i]==1 ? cross : cup;
        }
        double dx = articulated*x[0]+cross*x[1]+cup*x[2];
        double dy = articulated*y[0]+cross*y[1]+cup*y[2];
        double yaw = Math.toRadians(pose[3*palm+2]-shaftAngle);
        pinX = dx*Math.cos(yaw)-dy*Math.sin(yaw);
        pinY = dx*Math.sin(yaw)+dy*Math.cos(yaw);
        return grip;
    }

    void place(float[] pose, double turn) {
        for (int layer : layers) pose[3*layer+2] += (float)turn;
        for (WolfArmJoint joint : joints) joint.place(pose);
    }
}
