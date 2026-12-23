package wolf;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Reconnects the two local pins after the renderer interpolates their angles. */
record WolfArmJoint(int parent, int child, double parentX, double parentY, double childX, double childY) {
    static WolfArmJoint[] read(JSONArray joints) throws JSONException {
        if (joints == null) return new WolfArmJoint[0];
        WolfArmJoint[] result = new WolfArmJoint[joints.length()];
        for (int i = 0; i < result.length; i++) {
            JSONObject joint = joints.getJSONObject(i);
            JSONArray a = joint.getJSONArray("onParent");
            JSONArray b = joint.getJSONArray("onChild");
            result[i] = new WolfArmJoint(3 * joint.getInt("parent"), 3 * joint.getInt("child"),
                    a.getDouble(0), a.getDouble(1), b.getDouble(0), b.getDouble(1));
        }
        return result;
    }

    void place(float[] pose) {
        double a = Math.toRadians(pose[parent + 2]);
        double b = Math.toRadians(pose[child + 2]);
        double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b);
        double pinX = pose[parent] + ca * parentX - sa * parentY;
        double pinY = pose[parent + 1] + sa * parentX + ca * parentY;
        pose[child] = (float)(pinX - cb * childX + sb * childY);
        pose[child + 1] = (float)(pinY - sb * childX - cb * childY);
    }
}
