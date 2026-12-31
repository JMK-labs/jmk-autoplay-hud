package com.hkmc.cluster;






public class NavigationCluster {
    public static class DestinationName {
        public int type;
        public String name;
    }


    public static class CrossroadName {
        public String name;
    }

    public NavigationCluster(android.content.Context context) {
        throw new RuntimeException("stub");
    }

    public void updateTBTInfo(int displayType, int sideStreet, float direction, float distance, int distanceErr,
                              int combiSideStreet, int scale, int barGraphLevel, int barGraphLevelErr) {
        throw new RuntimeException("stub");
    }

    public void updateTBTSubInfo(float a, int b, int c, int d, int e, int f, int g, float h, int i, int j) {
        throw new RuntimeException("stub");
    }

    public void updateTBTSubInfo2C(int a, int b, int c, int d, int e, int f, int g, int h, int i) {
        throw new RuntimeException("stub");
    }

    public void updateLaneInfo(byte[] lanes) {
        throw new RuntimeException("stub");
    }

    public void updateTPTurnListNew(byte[] list) {
        throw new RuntimeException("stub");
    }

    public void updateTPCrossroadName(CrossroadName name) {
        throw new RuntimeException("stub");
    }

    public void updateTPFlexibleDestinationName(DestinationName name) {
        throw new RuntimeException("stub");
    }
}
