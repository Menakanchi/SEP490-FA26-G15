package com.vsos.core.failureanalysis;

import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.core.failureanalysis.DiagnosticSupport.*;

/** M1B composition over the existing M1A reader. No producer, persistence, controller or optimizer calls. */
public final class DiagnosticReport {
    private final HypothesisInvestigator investigator;
    public DiagnosticReport(){this(new HypothesisInvestigator());}
    public DiagnosticReport(HypothesisInvestigator investigator){this.investigator=Objects.requireNonNull(investigator);}
    public Map<String,Object> analyze(Run run) { return analyze(run,null); }
    public Map<String,Object> analyze(Run run,Run pairedOff) {
        return analyze(run,pairedOff,AnalysisContext.empty());
    }
    public Map<String,Object> analyze(Run run,Run pairedOff,AnalysisContext context) {
        AnalysisContext supplied=context==null?AnalysisContext.empty():context;
        Map<String,Object> envelope=mutable(new EvidenceReport().analyze(run,AnalysisContextValidator.verifiedBaseline(run,supplied)));
        @SuppressWarnings("unchecked") Map<String,Object> report=(Map<String,Object>)envelope.get("report");
        @SuppressWarnings("unchecked") Map<String,Object> input=(Map<String,Object>)envelope.get("input");
        List<Issue> issues=new EvidenceValidator().validate(run);
        var impact=new ImpactAnalyzer();var contact=impact.extract(run,issues);
        var verified=new AnalysisContextValidator().validate(run,supplied,issues,contact);
        var timeline=new AebTimelineBuilder().build(run,issues,contact);
        var nominal=geometry(run,issues,false);var applied=geometry(run,issues,true);
        Boolean core=run.get("result","/outcome/metrics/collision") instanceof Boolean b?b:null;
        var outcome=DiagnosisPolicy.outcome(core,contact.admissible(),verified.verifiedNoContact(),verified.clearanceLow(),verified.clearanceHigh(),verified.nearThreshold());
        var assessment=new DiagnosisPolicy().assess(run,timeline,contact,nominal.math,stationaryOutside(run,nominal.math),outcome);
        var braking=new PhysicalBrakingAnalyzer().analyze(run,issues,contact);
        ImpactAnalyzer.Contact offContact=pairedOff==null?null:impact.extract(pairedOff,new EvidenceValidator().validate(pairedOff));
        Map<String,Object> mitigation=impact.compare(run,pairedOff,contact,offContact);
        assessment=new DiagnosisPolicy().applyRequirements(assessment,verified.requirements());
        assessment=investigator.investigate(run,timeline,contact,braking,assessment,mitigation);
        List<SourceRef> contactRefs=contact.refs();
        List<SourceRef> outcomeRefs=contact.admissible()?contactRefs:verified.absenceRefs();
        report.put("physical_outcome",outcome.label().equals("UNKNOWN")?missing(outcome.reasons().getFirst(),null):contact.admissible()?observed(outcome.label(),null,"recorder",contactRefs.getFirst()):
                calculated(outcome.label(),"Q01",null,"recorder",null,outcomeRefs,List.of("Explicit reviewed complete-encounter absence and approved clearance policy; not an empty-array inference")));
        report.put("physical_outcome_basis",obj("basis",outcome.basis(),"claim_level",contact.admissible()?"OBSERVED_EVENT":verified.verifiedNoContact()?"REVIEWED_ABSENCE_POLICY":"UNKNOWN","authority_policy","FA_DIAGNOSTIC_CONSERVATIVE_V1",
                "source_refs",outcomeRefs.stream().map(SourceRef::json).toList(),"reason_codes",outcome.reasons()));
        report.put("observed_behavior",calculated(timeline.behavior(),"T01",null,"core",null,refs(run,"/outcome/metrics"),List.of("Core command evidence does not prove emitted/applied/consumed braking")));
        report.put("aeb_timeline",timeline.json());report.put("braking",braking);
        report.put("control_activity",timeline.unattributedPedal()?"CONTROL_ACTIVITY_UNATTRIBUTED":"NO_ELIGIBLE_PEDAL_SAMPLE");
        report.put("geometry_results",List.of(nominal.json,applied.json));
        Map<String,Object> feasible=feasibility(run,issues,timeline);
        feasible.put("calibration_applicability",verified.calibration("conditional_braking_model"));
        feasible.put("calibrated_physical_interpretation",missing("IN_DOMAIN".equals(verified.calibration("conditional_braking_model"))?
                "DOMAIN_MEMBERSHIP_DOES_NOT_CERTIFY_PHYSICAL_FEASIBILITY":"CALIBRATION_DEPENDENT_PHYSICAL_INTERPRETATION_BLOCKED",null));
        report.put("feasibility_results",List.of(feasible));
        report.put("physical_feasibility",missing("VALIDATED_DYNAMICS_UNCERTAINTY_AND_ACTION_CERTIFICATE_MISSING",null));
        report.put("physical_limit",missing("P05_CERTIFICATE_AND_REFERENCE_OPPORTUNITY_UNPROVEN",null));
        report.put("functional_candidates",assessment.candidates());report.put("failure_candidates",assessment.candidates());
        report.put("functional_assessment",assessment.functionalAssessment().equals("NOT_APPLICABLE")?na("AEB_OFF_FUNCTIONAL_ASSESSMENT_NOT_APPLICABLE",null):
                calculated(assessment.functionalAssessment(),"Q01",null,null,null,refs(run,"/outcome/metrics"),List.of("Functional support requires every approved claim-local predicate; no positive compliance or causal assertion")));
        report.put("root_cause_hypotheses",assessment.hypotheses());report.put("confirmed_root_cause",missing("CAUSAL_TRACE_REQUIREMENT_AND_ADJUDICATION_MISSING",null));
        report.put("impact_analysis",contact.json());
        report.put("paired_mitigation",mitigation);
        @SuppressWarnings("unchecked") Map<String,Object> original=(Map<String,Object>)report.get("objectives");
        report.put("objectives",new ObjectiveExplainer().explain(run,original,timeline,braking,contact,assessment,verified));
        report.put("analysis_context",verified.json());
        @SuppressWarnings("unchecked") Map<String,Object> collision=(Map<String,Object>)report.get("collision_evidence");
        collision.put("physical_event_impact",contact.json().get("recorded_relative_speed"));
        collision.put("recorded_contact",contact.json()); // Array cardinality and canonical flag stay as M1A read them.
        List<Map<String,Object>> disagreements=new ArrayList<>();
        if(core!=null&&core!=contact.admissible()&&(Boolean.TRUE.equals(core)||contact.admissible()))
            disagreements.add(obj("id","collision-authority","field_path","/report/physical_outcome","status","OPEN","resolution_policy",null,
                    "claim_refs",List.of(run.artifact("result").id()+"#/outcome/metrics/collision",run.artifact("collisions").id()),"reason_codes",List.of("COLLISION_AUTHORITY_DISAGREEMENT")));
        report.put("disagreements",disagreements);
        var calibration=EvidenceGates.calibration(null,Map.of(),true,false);
        var rawKinematics=EvidenceGates.calibration(null,Map.of(),false,false);
        List<Map<String,Object>> applicability=new ArrayList<>(verified.calibrations());
        if(applicability.stream().noneMatch(c->"pedal_to_deceleration".equals(c.get("field"))))applicability.add(obj("field","pedal_to_deceleration","status",calibration.status(),"reason_codes",calibration.reasons(),
                        "source_refs",List.of(run.ref("result","/outcome/case/carla/pedal_map").json(),new SourceRef(SPEC,"Q02").json())));
        applicability.add(obj("field","diagnostic_gt_kinematics_uncorrected","status",rawKinematics.status(),"reason_codes",rawKinematics.reasons()));
        report.put("calibration_applicability",applicability);
        List<EvidenceGates.Capability> capabilities=new ArrayList<>(List.of(
                EvidenceGates.capability("RECORDED_CONTACT",ordered("VALID_BINDING_AND_EPISODE",contact.admissible()),true),
                EvidenceGates.capability("VECTOR_CONTACT_SPEED",ordered("VALID_BINDING",contact.admissible(),"PRECONTACT_VECTORS",contact.vectorRelative()!=null),true),
                EvidenceGates.capability("NOMINAL_2D_GEOMETRY",ordered("DECLARED_CLOCK_FRAME_SHAPE",nominal.math!=null,"RESOLVED_TRANSLATION",nominal.math!=null&&nominal.math.complete(),"FULL_BBOX_TRANSFORM",false,"VALIDATED_GEOMETRY_UNCERTAINTY",false),true),
                EvidenceGates.capability("FUNCTIONAL_DIAGNOSIS",ordered("MODE_KNOWN",!timeline.behavior().equals("UNKNOWN"),"APPROVED_REQUIREMENT",!verified.requirements().isEmpty(),"APPROVED_CLAIM_LOCAL_PREDICATES",assessment.functionalAssessment().equals("FAILURE_SUPPORTED")),!timeline.off()),
                EvidenceGates.capability("PHYSICAL_AVOIDABILITY",ordered("NOMINAL_MODEL",profile(run),"VALIDATED_RESPONSE",false,"UNCERTAINTY_SET",false,"EXHAUSTIVE_ACTION_CERTIFICATE",false),true)));
        for(var candidate:assessment.candidates())capabilities.add(EvidenceGates.capability("FUNCTIONAL_DIAGNOSIS:"+candidate.get("id"),
                ordered("APPROVED_REQUIREMENT",verified.requirements().containsKey(candidate.get("type").toString()),"ALL_REQUIRED_PREDICATES","SUPPORTED".equals(candidate.get("status"))),true));
        report.put("evidence_sufficiency",capabilities.stream().map(EvidenceGates.Capability::json).toList());
        report.put("uncertainty_notes",List.of("UNCERTAINTY_BOUNDS_UNKNOWN","CLOCK_ALIGNMENT_UNKNOWN","NOMINAL_APPLIED_DIMENSION_MISMATCH","GEOMETRY_TRANSFORM_MISSING","NO_PROBABILITY_OR_CAUSAL_CONFIDENCE_ASSIGNED"));
        List<String> inconclusive=new ArrayList<>(List.of("OBSERVABILITY_UNPROVEN","CONTROL_WRITER_UNKNOWN","P05_CERTIFICATE_MISSING"));
        if(verified.requirements().isEmpty())inconclusive.add("REQUIREMENT_UNAPPROVED");
        if(verified.calibrations().isEmpty()||verified.calibrations().stream().anyMatch(c->"UNKNOWN".equals(c.get("status"))))inconclusive.add("CALIBRATION_DOMAIN_UNKNOWN");
        inconclusive.addAll(verified.reasons());
        if(!modeIs(run,"ON")&&!modeIs(run,"OFF"))inconclusive.add("AEB_MODE_UNRESOLVED");
        issues.stream().filter(i->i.code().startsWith("AEB_EVENT_")).map(Issue::code).distinct().forEach(inconclusive::add);
        if(timeline.pending())inconclusive.add("RESPONSE_WINDOW_RIGHT_CENSORED");inconclusive.addAll(outcome.reasons());
        report.put("inconclusive_reasons",inconclusive);
        report.put("legacy",obj("artifact_id",run.artifact("result").id(),"json_pointer","/evaluation"));
        @SuppressWarnings("unchecked") List<Map<String,Object>> oldRegistry=(List<Map<String,Object>>)input.get("artifacts");
        Map<String,Map<String,Object>> registry=new LinkedHashMap<>();oldRegistry.forEach(a->registry.put(a.get("id").toString(),a));
        if(pairedOff!=null)pairedOff.artifacts().values().forEach(a->registry.putIfAbsent(a.id(),a.json()));
        verified.artifacts().forEach(a->registry.putIfAbsent(a.id(),a.json()));
        investigator.artifacts().forEach(a->registry.putIfAbsent(a.id(),a.json()));
        registry.put(SPEC,specArtifact());input.put("artifacts",new ArrayList<>(registry.values()));
        input.put("analysis_context_version",supplied.schemaVersion());input.put("analysis_context_as_of",supplied.asOf()==null?null:supplied.asOf().toString());
        envelope.put("implementation_stage","M1B");envelope.put("analyzer_build_id","failure-analysis-m1b/1.0.3-batch03");
        envelope.put("handoff_reference",missing("MOBO_HANDOFF_OUT_OF_SCOPE_M1B",null));
        report.put("data_foundation",new DataFoundation().inspect(run,report,verified));
        report.put("physics_comparison",new PhysicsComparison().build(run,report));
        report.put("prediction_comparison",new PredictionComparison().build(run,report,issues));
        Map<String,Object> unresolvedCommand=investigator.unresolvedCommandInvestigation(run,timeline);
        if(unresolvedCommand!=null)report.put("unresolved_command_investigation",unresolvedCommand);
        report.put("human_explanation",new HumanReadableExplanation().build(run,report));
        envelope.put("content_digest",EvidenceReport.contentDigest(envelope));
        @SuppressWarnings("unchecked") Map<String,Object> frozen=(Map<String,Object>)freeze(envelope);return frozen;
    }
    private static Map<String,Boolean> ordered(Object... fields) {
        Map<String,Boolean> out=new LinkedHashMap<>();for(int i=0;i<fields.length;i+=2)out.put((String)fields[i],(Boolean)fields[i+1]);return out;
    }
    private record GeometryView(GeometryEngine.Result math,Map<String,Object> json) {}
    private GeometryView geometry(Run r,List<Issue> issues,boolean applied) {
        String id=applied?"APPLIED_DIMENSIONS_CORE_FRONT_ANCHOR":"NOMINAL_CORE_FRONT_ANCHOR";
        Double length=num(r,applied?"result":"bundle",applied?"/outcome/case/carla/physics_applied/length_m":"/vehicle/length_m"),
                width=num(r,applied?"result":"bundle",applied?"/outcome/case/carla/physics_applied/width_m":"/vehicle/width_m"),
                dt=carla(r)?num(r,"result","/outcome/case/carla/fixed_delta_seconds"):profile(r)?.05:null;
        var frames=rows(r,"result","/outcome/frames");List<GeometryEngine.State> states=new ArrayList<>();
        if(profile(r)&&positive(length)&&positive(width)&&positive(dt)&&!blocked(r,issues,"result"))for(var f:frames) {
            Double t=n(f.get("t")),front=n(f.get("ego_x")),x=n(f.get("ped_x")),y=n(f.get("ped_y"));
            if(t==null||front==null||x==null||y==null)states.add(null);
            else states.add(new GeometryEngine.State(t,new GeometryEngine.Vec(front-length/2,0),new GeometryEngine.Vec(x,y),0));
        }
        GeometryEngine.Result result=GeometryEngine.analyze(states,length==null||width==null||dt==null?null:new GeometryEngine.Body(length,width,PED_RADIUS,"core",FRAME,dt));
        List<SourceRef> refs=new ArrayList<>(refs(r,"/outcome/frames","/outcome/case/carla/physics_applied"));refs.add(r.ref("bundle","/vehicle"));
        GeometryEngine.Pet pet=result.complete()&&result.longitudinal().size()==1&&result.lateral().size()==1?
                GeometryEngine.pet(result.longitudinal().getFirst(),result.lateral().getFirst(),id+":crossing-area","core"):
                new GeometryEngine.Pet(null,"UNKNOWN",List.of("OCCUPANCY_UNRESOLVED_OR_ENCOUNTER_ASSOCIATION_REQUIRED"));
        List<String> assumptions=new ArrayList<>(PROJECTION);if(applied)assumptions.add("Applied dimensions anchored at recorded core front, not an observed bbox center transform");
        Map<String,Object> output=obj("id",id,"geometry_id",id,"trajectory_kind","ACTUAL_TRAJECTORY","clock_id","core","frame_id",FRAME,
                "length_m",length,"width_m",width,"radius_m",profile(r)?PED_RADIUS:null,
                "full_physical_geometry",missing("BBOX_CENTER_OFFSET_PITCH_ROLL_AND_MESH_MISSING",null),
                "decision_time",r.read("result","/outcome/metrics/aeb_decision_t","s","core").json(),
                "horizon_start",calculated(states.isEmpty()||states.getFirst()==null?null:states.getFirst().t(),"G03","s","core",FRAME,refs,assumptions),
                "horizon_end",calculated(states.isEmpty()||states.getLast()==null?null:states.getLast().t(),"G03","s","core",FRAME,refs,assumptions),
                "conflict",calculated(result.conflict(),"G03",null,"core",FRAME,refs,assumptions,result.conflict()==null?"GEOMETRY_UNRESOLVED":"GEOMETRIC_INTERSECTION_IS_NOT_CONTACT_AUTHORITY"),
                "intervals",result.conflicts().stream().map(i->interval(i,"core",refs,assumptions)).toList(),
                "minimum_signed_indicator",calculated(result.minimumSignedIndicator(),"G03","m","core",FRAME,refs,assumptions),
                "minimum_clearance",calculated(result.minimumClearance(),"G03","m","core",FRAME,refs,assumptions),
                "longitudinal_occupancy",result.longitudinal().stream().map(i->interval(i,"core",refs,assumptions)).toList(),
                "lateral_occupancy",result.lateral().stream().map(i->interval(i,"core",refs,assumptions)).toList(),
                "pet",calculated(pet.seconds(),"G04","s","core",FRAME,refs,assumptions,pet.seconds()==null?pet.reasons().getFirst():"BROAD_PHASE_NAMED_AREA_ONLY"),
                "pet_relation",calculated(pet.relation(),"G04",null,"core",FRAME,refs,assumptions),"resolved_horizon",result.complete(),
                "uncertainty",missing("GEOMETRY_UNCERTAINTY_BOUNDS_MISSING","m"),"reason_codes",result.reasons());
        return new GeometryView(result,output);
    }
    private boolean stationaryOutside(Run r,GeometryEngine.Result geometry) {
        var f=rows(r,"result","/outcome/frames");if(geometry==null||!geometry.complete()||f.size()<2||!geometry.lateral().isEmpty())return false;
        Double a=n(f.getLast().get("ped_y")),b=n(f.get(f.size()-2).get("ped_y")),v=n(f.getLast().get("ped_vy"));
        return a!=null&&a.equals(b)&&v!=null&&v==0;
    }
    private Map<String,Object> feasibility(Run r,List<Issue> issues,AebTimelineBuilder.Timeline timeline) {
        Double configured=num(r,"result","/outcome/params/max_deceleration"),vehicle=num(r,"bundle","/vehicle/max_brake_decel_mps2"),
                adapter=num(r,"result","/outcome/case/carla/full_brake_decel"),mu=num(r,"result","/outcome/case/road_friction"),
                jerk=num(r,"result","/outcome/params/brake_buildup_rate"),activation=num(r,"result","/outcome/params/brake_activation_delay");
        var envelope=StoppingModel.availableDeceleration(configured,vehicle,adapter,mu);
        Double reference=timeline.decision();String basis=timeline.off()?"HYPOTHETICAL_AEB_OFF_SHADOW_DECISION_NOT_OBSERVABILITY":"ACTUAL_CORE_DECISION_NOT_OBSERVABILITY";
        if(reference==null){reference=num(r,"result","/outcome/case/carla/perception_radar/ground_truth_aeb_decision_t");basis="HYPOTHETICAL_GT_SHADOW_DECISION_NOT_OBSERVABILITY";}
        var frames=rows(r,"result","/outcome/frames");Map<String,Object> state=null;int index=-1;
        if(reference!=null&&!blocked(r,issues,"result"))for(int i=0;i<frames.size();i++){Double t=n(frames.get(i).get("t"));if(t!=null&&Math.abs(t-reference)<1e-8){state=frames.get(i);index=i;break;}}
        Double v=state==null?null:n(state.get("ego_v")),front=state==null?null:n(state.get("ego_x")),cross=state==null?null:n(state.get("ped_x"));
        StoppingModel.Parameters p=positive(envelope.cap())&&positive(jerk)&&activation!=null&&activation>=0&&profile(r)?new StoppingModel.Parameters(envelope.cap(),jerk,activation+COMMAND_DELAY):null;
        StoppingModel.Stop stop=p!=null&&v!=null&&v>=0?StoppingModel.stop(v,p):null;
        StoppingModel.Breakdown parts=stop==null?null:StoppingModel.breakdown(v,p);
        Double gap=front!=null&&cross!=null?cross-PED_RADIUS-front:null;
        List<SourceRef> refs=new ArrayList<>(refs(r,"/outcome/params","/outcome/case/road_friction","/outcome/case/carla/full_brake_decel"));
        if(index>=0)refs.add(r.ref("result","/outcome/frames/"+index));
        if(!frames.isEmpty())refs.add(r.ref("result","/outcome/frames/"+(frames.size()-1)+"/t"));
        refs.add(r.ref("bundle","/vehicle"));
        List<String> assumptions=List.of("Flat road min(config,vehicle,adapter,mu*g), source command delay .10 s, initial deceleration zero",
                "Demanded envelope is assumed attainable in continuous ramp model; physical response/calibration unvalidated",
                "Near-side boundary ped_x-radius already includes radius once; unbuffered screen is not an approved safety margin");
        Map<String,Object> result=obj("id","CONDITIONAL_BRAKE_ONLY_STOPPING_SCREEN","model_id","P01-P04-flat-delay-ramp","action_set_id","EXISTING_CONFIG_BRAKE_ONLY",
                "reference_time",calculated(reference,"P04","s","core",FRAME,refs,assumptions),"reference_basis",basis,
                "available_deceleration",calculated(envelope.cap(),"P01","m/s\u00b2","core",FRAME,refs,assumptions),
                "known_cap_upper_bound",calculated(envelope.knownUpperBound(),"P01","m/s\u00b2","core",FRAME,refs,assumptions),
                "missing_envelope_bounds",envelope.missing(),"stopping_distance",calculated(stop==null?null:stop.distanceM(),"P02","m","core",FRAME,refs,assumptions),
                "stopping_time",calculated(stop==null?null:stop.seconds(),"P02","s","core",FRAME,refs,assumptions),
                "available_distance",calculated(gap,"G01","m","core",FRAME,refs,assumptions),
                "unbuffered_stopping_margin",calculated(gap!=null&&stop!=null?gap-stop.distanceM():null,"P04","m","core",FRAME,refs,assumptions),
                "stopping_margin",missing("APPROVED_SAFETY_MARGIN_MISSING","m"),"latest_decision_windows",List.of(),
                "latest_feasible_decision",missing("CERTIFIED_2D_DECISION_WINDOW_MISSING","s"),"avoidability",missing("VALIDATED_P05_SCOPE_AND_UNCERTAINTY_MISSING",null),
                "search_certificate",missing("P05_CERTIFICATE_MISSING",null),"calibration_applicability","UNKNOWN");
        result.put("stopping_distance_components",obj(
                "initial_speed",calculated(v!=null&&v>=0?v:null,"P02","m/s","core",FRAME,refs,assumptions),
                "delay_distance",calculated(parts==null?null:parts.delayDistanceM(),"P02","m","core",FRAME,refs,assumptions),
                "buildup_distance",calculated(parts==null?null:parts.buildupDistanceM(),"P02","m","core",FRAME,refs,assumptions),
                "constant_deceleration_distance",calculated(parts==null?null:parts.constantDecelerationDistanceM(),"P02","m","core",FRAME,refs,assumptions),
                "delay_duration",calculated(parts==null?null:parts.delaySeconds(),"P02","s","core",FRAME,refs,assumptions),
                "buildup_duration",calculated(parts==null?null:parts.buildupSeconds(),"P02","s","core",FRAME,refs,assumptions),
                "constant_deceleration_duration",calculated(parts==null?null:parts.constantDecelerationSeconds(),"P02","s","core",FRAME,refs,assumptions),
                "delay_interpretation","CONFIGURED_ACTIVATION_PLUS_SOURCE_SCHEDULE_COMPONENT_NOT_MEASURED_PHYSICAL_LAG",
                "stopping_reference","HYPOTHETICAL_ZERO_INITIAL_DECELERATION_AT_REFERENCE"));
        result.put("model_parameter_sources",obj(
                "configured_max_deceleration",r.read("result","/outcome/params/max_deceleration","m/s²","core").json(),
                "vehicle_deceleration_cap",r.read("bundle","/vehicle/max_brake_decel_mps2","m/s²",null).json(),
                "adapter_deceleration_cap",r.read("result","/outcome/case/carla/full_brake_decel","m/s²",null).json(),
                "road_friction",r.read("result","/outcome/case/road_friction",null,null).json(),
                "brake_buildup_rate",r.read("result","/outcome/params/brake_buildup_rate","m/s³","core").json(),
                "configured_activation_delay",r.read("result","/outcome/params/brake_activation_delay","s","core").json(),
                "source_schedule_component",calculated(profile(r)?COMMAND_DELAY:null,"P02","s","core",FRAME,refs,assumptions)));
        if(p!=null&&v!=null&&v>=0&&gap!=null) {
            var req=StoppingModel.requiredEnvelope(v,gap,p.jerk(),p.delay(),0,p.cap());
            result.put("required_cap_within_declared_envelope",calculated(req.requiredCap(),"P03","m/s\u00b2","core",FRAME,refs,assumptions,req.status()));
            result.put("ideal_distance_lower_bound",calculated(StoppingModel.ideal(v,p.cap()).distanceM(),"P03","m","core",FRAME,refs,assumptions));
            Double y=n(state.get("ped_y")),vy=n(state.get("ped_vy")),length=num(r,"bundle","/vehicle/length_m"),width=num(r,"bundle","/vehicle/width_m");
            double horizon=timeline.coreEnd()==null||reference==null?0:timeline.coreEnd()-reference;
            if(y!=null&&vy!=null&&positive(length)&&positive(width)&&horizon>0) {
                var target=new AvoidabilityAnalyzer.Target(new AvoidabilityAnalyzer.Range(cross,cross),new AvoidabilityAnalyzer.Range(y,y),new AvoidabilityAnalyzer.Range(0,0),new AvoidabilityAnalyzer.Range(vy,vy));
                var scope=new AvoidabilityAnalyzer.Scope("core",FRAME,"NOMINAL_CORE_FRONT_ANCHOR","EXISTING_CONFIG_BRAKE_ONLY",List.of(),List.of(),false);
                var screen=AvoidabilityAnalyzer.screen(front,v,length,width,PED_RADIUS,target,horizon,List.of(new AvoidabilityAnalyzer.Action("RECORDED_CONFIG_DEMAND",p)),scope,.001,15);
                result.put("conditional_2d_example",obj("trajectory_kind","COUNTERFACTUAL_ACTION","horizon_s",horizon,"horizon_scope","REMAINING_RECORDED_EPISODE_CENSORED",
                        "formula_id","fa-formula/3.0.0:P05","source_refs",refs.stream().map(SourceRef::json).toList(),
                        "uncertainty_set",missing("VALIDATED_UNCERTAINTY_SET_MISSING",null),
                        "assumptions",List.of("Illustrative point-state constant-velocity target, not validated uncertainty bounds or controller-delivered inputs","One configured brake demand, not an exhaustive physical action set"),
                        "actions",screen.actions().stream().map(a->obj("action_id",a.actionId(),"enclosure_result",a.proof(),"interval_boxes",a.enclosures())).toList(),
                        "avoidability",missing("POINT_ASSUMPTION_NOT_VALIDATED_UNCERTAINTY",null),"reason_codes",screen.missing()));
            }
        }
        // Existing context has no reviewed, interval-bound attestation of applied controls,
        // or authoritative core-to-recorder clock mapping. Zero speed change or a missing
        // command cannot establish an unbraked path or exclude an earlier collision.
        result.put("unbuffered_predecision_screen_windows",List.of());
        result.put("unbuffered_screen_latest",missing("UNBRAKED_PATH_AND_PRECONTACT_ORDER_UNVERIFIED","s"));
        result.put("predecision_window_evidence",obj("status","UNKNOWN",
                "reason_codes",List.of("UNBRAKED_PATH_UNVERIFIED","CORE_RECORDER_CLOCK_ALIGNMENT_UNKNOWN","PRECONTACT_ORDER_UNVERIFIED"),
                "interpretation","No earlier stopping opportunity or late decision is inferred from this unavailable window"));
        result.put("pointwise_screens",pointwiseScreens(r,issues,timeline,p,refs,assumptions));
        return result;
    }

    private List<Map<String,Object>> pointwiseScreens(Run r,List<Issue> issues,AebTimelineBuilder.Timeline timeline,
            StoppingModel.Parameters p,List<SourceRef> baseRefs,List<String> assumptions) {
        List<Map<String,Object>> out=new ArrayList<>();
        var frames=rows(r,"result","/outcome/frames");
        String[] names={"DETECTION",timeline.off()?"SHADOW_DECISION":"DECISION","COMMAND"};
        Double[] times={timeline.detection(),timeline.decision(),timeline.command()};
        String[] pointers={"first_detection_t","aeb_decision_t","brake_onset_t"};
        for(int k=0;k<names.length;k++) {
            int index=-1;
            if(times[k]!=null&&!blocked(r,issues,"result"))for(int i=0;i<frames.size();i++) {
                Double t=n(frames.get(i).get("t"));if(t!=null&&Math.abs(t-times[k])<1e-8){index=i;break;}
            }
            List<SourceRef> refs=new ArrayList<>(baseRefs);refs.add(r.ref("result","/outcome/metrics/"+pointers[k]));
            if(index>=0)refs.add(r.ref("result","/outcome/frames/"+index));
            var frame=index<0?Map.<String,Object>of():frames.get(index);
            Double speed=n(frame.get("ego_v")),ego=n(frame.get("ego_x")),ped=n(frame.get("ped_x"));
            Double gap=ego==null||ped==null?null:ped-PED_RADIUS-ego;
            // At command the initial deceleration and physical response are not established;
            // reapplying the decision-to-command delay would count elapsed time twice.
            boolean command=k==2;
            StoppingModel.Stop screen=!command&&p!=null&&speed!=null&&speed>=0?StoppingModel.stop(speed,p):null;
            String missingReason=command?"COMMAND_INITIAL_DECELERATION_AND_PHYSICAL_RESPONSE_UNVERIFIED":"MODEL_INPUT_OR_EVENT_FRAME_MISSING";
            out.add(obj("event",names[k],"reference_time",calculated(times[k],"P04","s","core",FRAME,refs,assumptions),
                    "speed",calculated(speed!=null&&speed>=0?speed:null,"P02","m/s","core",FRAME,refs,assumptions),
                    "available_distance",calculated(gap,"G01","m","core",FRAME,refs,assumptions),
                    "stopping_distance",calculated(screen==null?null:screen.distanceM(),"P02","m","core",FRAME,refs,assumptions,screen==null?missingReason:"POINT_STATE_CONDITIONAL"),
                    "unbuffered_stopping_margin",calculated(screen==null||gap==null?null:gap-screen.distanceM(),"P04","m","core",FRAME,refs,assumptions,screen==null||gap==null?missingReason:"POINT_STATE_CONDITIONAL"),
                    "scope","POINT_STATE_ONLY_NOT_A_PRECONTACT_OR_LATE_BRAKING_CLAIM",
                    "precontact_order",missing("CORE_RECORDER_CLOCK_ALIGNMENT_UNKNOWN",null),
                    "reason_codes",List.of("PRECONTACT_ORDER_UNVERIFIED","NO_PROVEN_UNBRAKED_PATH")));
        }
        return out;
    }
}
