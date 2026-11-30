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
        Object refBasis=at(report,"/feasibility_results/0/reference_basis");
        String stoppingPath="/feasibility_results/0/stopping_distance";
        if(ref==null) {
            Double detectionRef=numberEvidence(report,"/feasibility_results/0/pointwise_screens/0/reference_time",Set.of("OBSERVED","DERIVED","CONDITIONAL"));
            if(detectionRef!=null&&"DETECTION".equals(at(report,"/feasibility_results/0/pointwise_screens/0/event"))) {
                ref=detectionRef;
                refBasis="ACTUAL_CORE_DETECTION_NOT_DECISION";
                stoppingPath="/feasibility_results/0/pointwise_screens/0/stopping_distance";
            }
        }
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
        Double stopping=ref==null?null:numberEvidence(report,stoppingPath,Set.of("DERIVED","CONDITIONAL"));
        // B: the collision recorder ran and listed no contact, and the core also reports none. This is not a verified
        // no-contact verdict (coverage stays unproven), so it is shown as CONDITIONAL "no contact recorded" only.
        boolean coreNoCollision=Boolean.FALSE.equals(run.get("result","/outcome/metrics/collision"));
        boolean noContactRecorded=recorded==null&&coreNoCollision&&at(report,"/impact_analysis/reason_codes") instanceof List<?> codes
                &&codes.contains("NO_RECORDED_CONTACT")&&!Boolean.TRUE.equals(at(report,"/impact_analysis/admissible_recorded_contact"));
        // A: observed stopping distance on the same reference as the prediction: distance the ego travelled in the
        // recorded frames from the reference frame to the first frame where it is stopped. Contact, AEB OFF, and
        // unbraked runs have no AEB stopping trajectory and are marked NOT_APPLICABLE instead of UNKNOWN.
        Object behavior=at(report,"/observed_behavior/value");
        boolean collided=Boolean.TRUE.equals(recorded)||Boolean.TRUE.equals(run.get("result","/outcome/metrics/collision"));
        boolean aebOff=modeIs(run,"OFF")||"OFF_HYPOTHETICAL_ONLY".equals(behavior);
        boolean noBrakeCommand="NO_RECORDED_AEB_COMMAND".equals(behavior)||"AEB_DECISION_PENDING".equals(behavior);
        Double observedStop=null;Integer stopIndex=null;String stopReason="SAME_REFERENCE_OBSERVED_STOP_UNAVAILABLE";
        String stopNaReason=null;
        if(collided) {
            stopReason="RUN_ENDED_BY_CONTACT";stopNaReason=stopReason;
        } else if(aebOff) {
            stopReason="AEB_OFF_NO_BRAKING";stopNaReason=stopReason;
        } else if(noBrakeCommand&&coreNoCollision) {
            stopReason="NO_AEB_BRAKING_COMMAND";stopNaReason=stopReason;
        } else if(index>=0&&front!=null&&!Boolean.TRUE.equals(recorded)&&coreNoCollision) {
            stopReason="OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES";
            for(int i=index;i<frames.size();i++) {
                Double v=n(frames.get(i).get("ego_v")),xi=n(frames.get(i).get("ego_x"));
                if(v==null||xi==null){stopReason="RECORDED_FRAME_STATE_MISSING";break;}
                if(v<=STOPPED_MPS){if(xi>=front){observedStop=xi-front;stopIndex=i;}break;}
            }
        }
        List<Map<String,Object>> refs=new ArrayList<>();
        if(index>=0)refs.add(run.ref("result","/outcome/frames/"+index).json());
        if(run.artifact("bundle")!=null)refs.add(run.ref("bundle","/vehicle").json());
        List<Map<String,Object>> stopRefs=new ArrayList<>();
        if(stopIndex!=null){stopRefs.add(run.ref("result","/outcome/frames/"+index).json());stopRefs.add(run.ref("result","/outcome/frames/"+stopIndex).json());}
        Map<String,Object> collisionRow=row(usable?Boolean.valueOf(overlap!=null):null,noContactRecorded?Boolean.FALSE:recorded,
                noContactRecorded?"CONDITIONAL":Objects.toString(at(report,"/physical_outcome/status"),"UNKNOWN"),null,
                noContactRecorded?"NO_CONTACT_RECORDED_COVERAGE_UNVERIFIED":"HORIZON_AND_CLOCK_UNVERIFIED",
                refs,"core",sourceRefs(report,noContactRecorded?"/impact_analysis":"/physical_outcome"),at(report,"/physical_outcome/clock_id"));
        Map<String,Object> timeRow=row(overlap==null?null:ref+overlap,observedTime,"OBSERVED","s","CLOCK_ALIGNMENT_UNVERIFIED",
                refs,"core",sourceRefs(report,"/impact_analysis/contact_time"),at(report,"/impact_analysis/contact_time/clock_id"));
        Map<String,Object> speedRow=row(overlap==null?null:Math.hypot(speed,vy),observedSpeed,"OBSERVED","m/s","PLANAR_AND_RECORDED_VELOCITY_SEMANTICS_UNVERIFIED",
                refs,"core",sourceRefs(report,"/impact_analysis/recorded_relative_speed"),at(report,"/impact_analysis/recorded_relative_speed/clock_id"));
        if(usable&&overlap==null)for(Map<String,Object> r:List.of(timeRow,speedRow))notApplicableSide(r,"predicted","NO_COLLISION_PREDICTED_IN_HORIZON");
        if(noContactRecorded)for(Map<String,Object> r:List.of(timeRow,speedRow))notApplicable(r,"NO_CONTACT_RECORDED");
        Map<String,Object> stoppingRow=row(stopping,observedStop,"DERIVED","m",stopReason,
                sourceRefs(report,stoppingPath),at(report,stoppingPath+"/clock_id"),stopRefs,"core");
        if(stopNaReason!=null)notApplicable(stoppingRow,stopNaReason);
        return obj("schema_version","vehicsim.fa-prediction-comparison/v1", "simulator",run.get("result","/simulator"),
                "reference_time_s",ref,"reference_clock","core", "horizon_s",HORIZON,
                "reference_basis",refBasis,
                "precontact_order","UNVERIFIED", "source_url",PAPER,"stopping_source_url",BRAKING_PAPER,
                "assumptions_vi","Va chạm: xe và mục tiêu giữ vận tốc tại mốc, chưa tính phanh sau mốc; hình dạng ước lượng. Quãng dừng: giả định phanh theo cấu hình, là phép tính riêng.",
                "geometry_assumptions","Fixed-heading axis-aligned vehicle rectangle; target 0.6 m square approximation, target longitudinal velocity zero; no calibrated actor transform",
                "source_refs",refs,
                "collision",collisionRow,
                "collision_time_s",timeRow,
                "impact_speed_mps",speedRow,
                "stopping_distance_m",stoppingRow);
    }
    /** Ego speed at or below this counts as stopped in the recorded frames (m/s). */
    static final double STOPPED_MPS=0.1;
    /** Marks the observed side of a row as not applicable and records the row reason code. */
    private static void notApplicable(Map<String,Object> row,String reason) {
        notApplicableSide(row,"observed",reason);
        row.put("reason_code",reason);
    }
    @SuppressWarnings("unchecked")
    private static void notApplicableSide(Map<String,Object> row,String side,String reason) {
        Map<String,Object> entry=(Map<String,Object>)row.get(side);
        entry.put("status","NOT_APPLICABLE");entry.put("reason_codes",List.of(reason));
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
