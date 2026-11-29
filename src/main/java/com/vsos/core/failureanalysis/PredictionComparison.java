package com.vsos.core.failureanalysis;

import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.core.failureanalysis.DiagnosticSupport.*;

/** Conditional, descriptive prediction; never used for diagnosis, approval, or objectives. */
final class PredictionComparison {
    private static final double HORIZON = 5.0;
    private static final String PAPER = "https://doi.org/10.1016/j.trf.2014.06.015";
    private static final String BRAKING_PAPER = "https://archive.air.cit.tum.de/2018/Main/Publications/Magdici2017.pdf";

    /** 2D axis-aligned rectangles, constant relative velocity. Entry times are intersected across both axes.
     * This is a restricted geometric implementation of the bounding-box approach discussed by Schwarz §3;
     * it is not the paper's general rotating-calipers algorithm or a calibrated CARLA collision model. */
    static Double firstOverlap(double front,double length,double width,double targetX,double targetY,
                               double egoV,double targetVy,double radius,double horizon) {
        double[] input={front,length,width,targetX,targetY,egoV,targetVy,radius,horizon};
        for(double v:input)if(!Double.isFinite(v))return null;
        if(length<=0||width<=0||egoV<0||radius<=0||horizon<=0)return null;
        // Relative target centre must be inside the sum of half-extents on both axes.
        double rx=targetX-(front-length/2), ry=targetY;
        double[][] axes={{rx,-egoV,length/2+radius},{ry,targetVy,width/2+radius}};
        double start=0,end=horizon;
        for(double[] a:axes) {
            if(a[1]==0) { if(Math.abs(a[0])>a[2])return null; continue; }
            double t1=(-a[2]-a[0])/a[1],t2=(a[2]-a[0])/a[1];
            start=Math.max(start,Math.min(t1,t2)); end=Math.min(end,Math.max(t1,t2));
            if(start>end)return null;
        }
        return start;
    }

    Map<String,Object> build(Run run,Map<String,Object> report,List<Issue> issues) {
        Double ref=numberEvidence(report,"/feasibility_results/0/reference_time",Set.of("OBSERVED","DERIVED","CONDITIONAL"));
        List<Map<String,Object>> frames=rows(run,"result","/outcome/frames");
        Map<String,Object> state=null;int index=-1;
        boolean identityValid=run.identityIssues().stream().noneMatch(i->i.status()==Status.INVALID||i.status()==Status.CONFLICTING);
        if(ref!=null&&ref>=0&&identityValid&&profile(run)&&!blocked(run,issues,"result")) {
            for(int i=0;i<frames.size();i++) {
                Double t=n(frames.get(i).get("t"));
                if(t!=null&&Math.abs(t-ref)<1e-8){state=frames.get(i);index=i;break;}
            }
        }
        Double front=state==null?null:n(state.get("ego_x")), speed=state==null?null:n(state.get("ego_v")),
                x=state==null?null:n(state.get("ped_x")),y=state==null?null:n(state.get("ped_y")),
                vy=state==null?null:n(state.get("ped_vy")),length=num(run,"bundle","/vehicle/length_m"),width=num(run,"bundle","/vehicle/width_m");
        // Limit the projection to the inspected pedestrian-crossing profile; never assume a lead vehicle's target vx is zero.
        boolean usable=state!=null&&front!=null&&speed!=null&&speed>=0&&x!=null&&y!=null&&vy!=null&&positive(length)&&positive(width)
                &&num(run,"result","/outcome/case/pedestrian_speed_mps")!=null;
        Double overlap=usable?firstOverlap(front,length,width,x,y,speed,vy,PED_RADIUS,HORIZON):null;
        if(overlap!=null&&overlap<=0){usable=false;overlap=null;} // Already overlapping is not a future prediction.
        Object result=validEvidence(report,"/physical_outcome",Set.of("OBSERVED","DERIVED","CONDITIONAL"));
        Boolean recorded="COLLISION".equals(result)?Boolean.TRUE:null;
        if(("SAFE".equals(result)||"NEAR_MISS".equals(result))
                &&"VERIFIED_NO_CONTACT_AND_APPROVED_CLEARANCE".equals(at(report,"/physical_outcome_basis/basis")))recorded=false;
        Double observedTime=numberEvidence(report,"/impact_analysis/contact_time",Set.of("OBSERVED"));
        Double observedSpeed=numberEvidence(report,"/impact_analysis/recorded_relative_speed",Set.of("OBSERVED"));
        Double stopping=ref==null?null:numberEvidence(report,"/feasibility_results/0/stopping_distance",Set.of("DERIVED","CONDITIONAL"));
        List<Map<String,Object>> refs=new ArrayList<>();
        if(index>=0)refs.add(run.ref("result","/outcome/frames/"+index).json());
        if(run.artifact("bundle")!=null)refs.add(run.ref("bundle","/vehicle").json());
        return obj("schema_version","vehicsim.fa-prediction-comparison/v1", "simulator",run.get("result","/simulator"),
                "reference_time_s",ref,"reference_clock","core", "horizon_s",HORIZON,
                "reference_basis",at(report,"/feasibility_results/0/reference_basis"),
                "precontact_order","UNVERIFIED", "source_url",PAPER,"stopping_source_url",BRAKING_PAPER,
                "assumptions_vi","Va chạm: xe và mục tiêu giữ vận tốc tại mốc, chưa tính phanh sau mốc; hình dạng ước lượng. Quãng dừng: giả định phanh theo cấu hình, là phép tính riêng.",
                "geometry_assumptions","Fixed-heading axis-aligned vehicle rectangle; target 0.6 m square approximation, target longitudinal velocity zero; no calibrated actor transform",
                "source_refs",refs,
                "collision",row(usable?Boolean.valueOf(overlap!=null):null,recorded,
                        Objects.toString(at(report,"/physical_outcome/status"),"UNKNOWN"),null,"HORIZON_AND_CLOCK_UNVERIFIED",
                        refs,"core",sourceRefs(report,"/physical_outcome"),at(report,"/physical_outcome/clock_id")),
                "collision_time_s",row(overlap==null?null:ref+overlap,observedTime,"OBSERVED","s","CLOCK_ALIGNMENT_UNVERIFIED",
                        refs,"core",sourceRefs(report,"/impact_analysis/contact_time"),at(report,"/impact_analysis/contact_time/clock_id")),
                "impact_speed_mps",row(overlap==null?null:Math.hypot(speed,vy),observedSpeed,"OBSERVED","m/s","PLANAR_AND_RECORDED_VELOCITY_SEMANTICS_UNVERIFIED",
                        refs,"core",sourceRefs(report,"/impact_analysis/recorded_relative_speed"),at(report,"/impact_analysis/recorded_relative_speed/clock_id")),
                "stopping_distance_m",row(stopping,null,"OBSERVED","m","SAME_REFERENCE_OBSERVED_STOP_UNAVAILABLE",
                        sourceRefs(report,"/feasibility_results/0/stopping_distance"),at(report,"/feasibility_results/0/stopping_distance/clock_id"),List.of(),null));
    }
    private static Object validEvidence(Object report,String path,Set<String> statuses) {
        Object status=at(report,path+"/status");
        return status instanceof String s&&statuses.contains(s)?at(report,path+"/value"):null;
    }
    private static Double numberEvidence(Object report,String path,Set<String> statuses) {
        return n(validEvidence(report,path,statuses));
    }
    private static List<?> sourceRefs(Object report,String path) {
        Object refs=at(report,path+"/source_refs");return refs instanceof List<?> l?l:List.of();
    }
    private static Map<String,Object> evidence(Object value,String status,String unit,Object clock,List<?> refs,String reason) {
        return obj("value",value,"status",value==null?"UNKNOWN":status,"unit",unit,"clock_id",clock,
                "frame_id",null,"source_refs",refs,"formula_id",null,"assumptions",List.of(),"bounds",null,
                "reason_codes",value==null||"CONDITIONAL".equals(status)?List.of(reason):List.of());
    }
    private static Map<String,Object> row(Object predicted,Object observed,String ostatus,String unit,String reason,
                                          List<?> predictedRefs,Object predictedClock,List<?> observedRefs,Object observedClock) {
        return obj("predicted",evidence(predicted,"CONDITIONAL",unit,predictedClock,predictedRefs,"MODEL_ASSUMPTIONS_REQUIRED"),
                "observed",evidence(observed,ostatus,unit,observedClock,observedRefs,reason),
                "comparison_status","NOT_COMPARABLE","difference",null,"reason_code",reason);
    }
}
