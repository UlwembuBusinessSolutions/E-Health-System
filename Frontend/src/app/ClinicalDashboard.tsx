import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { Activity, Users, ClipboardList, FileText, ArrowRight, Clock, CircleCheck } from "lucide-react";
import { getInProgressConsultations } from "@/shared/api/consultations";
import "./clinical-dashboard.css";

// Restore the clinical layout from dev-frontend (0295537), using the current
// patient workflows and real unsigned consultations instead of its demo data.
const modules = [
  { title: "Clinical Services", description: "Access and manage clinical services through the patient queue.", icon: Activity, path: "/app/queue" },
  { title: "Consultations", description: "Select a patient to view and manage their clinical encounters.", icon: ClipboardList, path: "/app/patients" },
  { title: "Diagnosis", description: "Select a patient to record diagnoses within their consultation.", icon: FileText, path: "/app/patients" },
  { title: "Laboratory", description: "Laboratory requests are not yet available.", icon: Activity, path: null },
  { title: "Patient Search", description: "Quickly locate patient records for clinical care.", icon: Users, path: "/app/patients" },
  { title: "Prescriptions", description: "Select a patient to manage prescriptions within their consultation.", icon: FileText, path: "/app/patients" },
  { title: "Referrals", description: "Select a patient to record a referral in their consultation outcome.", icon: ArrowRight, path: "/app/patients" },
  { title: "Vitals", description: "Capture and review patient vital signs.", icon: Activity, path: "/app/vitals" },
];

export function ClinicalDashboard() {
  const consultations = useQuery({
    queryKey: ["in-progress-consultations"],
    queryFn: getInProgressConsultations,
    retry: false,
  });
  const stats = [
    { label: "Patients Today", value: "—", hint: "Daily total unavailable", icon: Users, tone: "" },
    { label: "Consultations", value: consultations.data?.length ?? "—", hint: "Your unsigned consultations", icon: ClipboardList, tone: "" },
    { label: "Waiting", value: "—", hint: "View the patient queue", icon: Clock, tone: "warning" },
    { label: "Completed", value: "—", hint: "Daily total unavailable", icon: CircleCheck, tone: "success" },
  ];

  return (
    <div className="clinical-dashboard-page">
      <div className="clinical-dashboard-header">
        <div>
          <div className="clinical-page-eyebrow">CLINICAL SERVICES</div>
          <h1>Clinical Dashboard</h1>
          <p>Manage clinical activities, patient consultations, diagnoses and healthcare services.</p>
        </div>
        <div className="clinical-header-icon"><Activity aria-hidden /></div>
      </div>
      <div className="clinical-stat-grid">
        {stats.map(({ label, value, hint, icon: Icon, tone }) => (
          <div className="clinical-stat-card" key={label}>
            <div className={`clinical-stat-icon ${tone}`}><Icon aria-hidden /></div>
            <div><span>{label}</span><strong>{value}</strong><small>{hint}</small></div>
          </div>
        ))}
      </div>
      <section className="clinical-section" aria-labelledby="clinical-modules-heading">
        <div className="clinical-section-header">
          <div><h2 id="clinical-modules-heading">Clinical Modules</h2><p>Select a clinical module to continue.</p></div>
        </div>
        <div className="clinical-module-grid">
          {modules.map(({ title, description, icon: Icon, path }) => {
            const content = <>
              <div className="clinical-module-icon"><Icon aria-hidden /></div>
              <div className="clinical-module-content"><h3>{title}</h3><p>{description}</p></div>
              {path && <div className="clinical-module-arrow"><ArrowRight aria-hidden /></div>}
            </>;
            return path
              ? <Link key={title} className="clinical-module-card" to={path}>{content}</Link>
              : <button key={title} type="button" className="clinical-module-card" disabled>{content}</button>;
          })}
        </div>
      </section>
      <section className="clinical-section" aria-labelledby="clinical-activity-heading">
        <div className="clinical-section-header">
          <div><h2 id="clinical-activity-heading">Clinical Activity</h2><p>Your consultations in progress.</p></div>
        </div>
        <div className="clinical-activity-card">
          {consultations.isPending ? <p className="p-5">Loading consultations…</p>
            : consultations.isError ? <p className="p-5" role="alert">Could not load consultations. <button type="button" onClick={() => consultations.refetch()}>Try again</button></p>
            : consultations.data.length === 0 ? <p className="p-5">No consultations in progress.</p>
            : consultations.data.map((entry) => (
              <Link className="clinical-activity-item" key={entry.consultationId}
                to={`/app/patients/${entry.patientId}?visitId=${entry.visitId}&tab=consultation`}>
                <div className="clinical-activity-icon"><ClipboardList aria-hidden /></div>
                <div><strong>{entry.patientName}</strong><span>{entry.patientMpi} · {entry.facilityName}</span></div>
                <small>Continue consultation →</small>
              </Link>
            ))}
        </div>
      </section>
    </div>
  );
}
