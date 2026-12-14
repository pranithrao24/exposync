import type { LucideIcon } from 'lucide-react'
import {
  Award,
  Building2,
  CalendarCheck,
  Compass,
  Cpu,
  Eye,
  Factory,
  FileCheck2,
  FolderKanban,
  GraduationCap,
  QrCode,
  Send,
  ShieldCheck,
  UserCheck,
  Wrench,
} from 'lucide-react'
import industrialVisitsImg from '../../assets/images/exposure-industrial-visit.jpg'
import practicalTrainingImg from '../../assets/images/exposure-practical-training.jpg'
import professionalShadowingImg from '../../assets/images/exposure-professional-shadowing.jpg'
import liveProjectsImg from '../../assets/images/exposure-live-industry-project.jpg'
import supervisedEquipmentImg from '../../assets/images/exposure-supervised-equipment.jpg'

export type ExposureTypeInfo = {
  id: string
  title: string
  shortDesc: string
  image: string
  imageAlt: string
  icon: LucideIcon
  badgeClass: string
  borderClass: string
  iconBgClass: string
  whatItMeans: string
  whatStudentsLearn: string[]
  keyBenefits: string[]
  illustrativeExample: string
}

export const EXPOSURE_TYPES: ExposureTypeInfo[] = [
  {
    id: 'industrial-visits',
    title: 'Industrial Visits',
    shortDesc: 'Guided facility walkthroughs connecting classroom concepts to live production floors.',
    image: industrialVisitsImg,
    imageAlt: 'Participants in safety helmets and high-visibility vests on a guided industrial site walkthrough',
    icon: Factory,
    badgeClass: 'bg-white/90 text-blue-800 border border-blue-200/80 backdrop-blur-md dark:bg-[#080808]/85 dark:text-blue-300 dark:border-blue-400/35',
    borderClass: 'hover:border-blue-500/60',
    iconBgClass: 'bg-blue-600 text-white',
    whatItMeans:
      'Structured group visits hosted by verified industries where students observe real manufacturing, automation, or operational workflows under supervision.',
    whatStudentsLearn: [
      'Industrial safety protocols and workplace discipline',
      'End-to-end production, telemetry, and quality workflows',
      'How theoretical engineering concepts operate at scale',
    ],
    keyBenefits: [
      'College-coordinated bookings with verified QR attendance',
      'Direct industry assessment and completion certificate',
    ],
    illustrativeExample:
      'Illustrative example: A half-day guided tour of an industrial automation and telemetry facility with a safety briefing and supervisor Q&A.',
  },
  {
    id: 'practical-training',
    title: 'Practical Training',
    shortDesc: 'Hands-on technical workshops and skill-building sessions led by industry practitioners.',
    image: practicalTrainingImg,
    imageAlt: 'Engineering student wearing safety goggles during hands-on workshop training',
    icon: Wrench,
    badgeClass: 'bg-white/90 text-emerald-800 border border-emerald-200/80 backdrop-blur-md dark:bg-[#080808]/85 dark:text-emerald-300 dark:border-emerald-400/35',
    borderClass: 'hover:border-emerald-500/60',
    iconBgClass: 'bg-emerald-600 text-white',
    whatItMeans:
      'Focused, instructor-led practical sessions where students apply tools, instruments, or software workflows on structured tasks.',
    whatStudentsLearn: [
      'Hands-on troubleshooting and calibration techniques',
      'Industry-standard tooling and operational checklists',
      'Applied problem-solving under mentor guidance',
    ],
    keyBenefits: [
      'Rubric-based evaluation and verified skill endorsements',
      'Custom exposure requests supported for college cohorts',
    ],
    illustrativeExample:
      'Illustrative example: A two-day workshop on PLC ladder logic and industrial sensor telemetry with practical lab exercises.',
  },
  {
    id: 'professional-shadowing',
    title: 'Professional Shadowing',
    shortDesc: 'Focused observation alongside practicing engineers, analysts, and operations leads.',
    image: professionalShadowingImg,
    imageAlt: 'Engineering students observing an industry instructor demonstrating a CNC machine',
    icon: Eye,
    badgeClass: 'bg-white/90 text-violet-800 border border-violet-200/80 backdrop-blur-md dark:bg-[#080808]/85 dark:text-violet-300 dark:border-violet-400/35',
    borderClass: 'hover:border-violet-500/60',
    iconBgClass: 'bg-violet-600 text-white',
    whatItMeans:
      'Close observation of working professionals during daily engineering reviews, diagnostics, or operational planning.',
    whatStudentsLearn: [
      'Real-world engineering decision-making and communication',
      'Cross-functional coordination across technical teams',
      'Professional workplace ethics and documentation habits',
    ],
    keyBenefits: [
      'Clarity on career pathways before graduation',
      'Verified attendance and mentor feedback logged to Passport',
    ],
    illustrativeExample:
      'Illustrative example: Shadowing a reliability engineering team during scheduled diagnostics and shift handover reviews.',
  },
  {
    id: 'live-industry-projects',
    title: 'Live Industry Projects',
    shortDesc: 'Mentor-guided individual or team deliverables solving real operational challenges.',
    image: liveProjectsImg,
    imageAlt: 'Engineering students collaborating on an applied robotics project prototype',
    icon: FolderKanban,
    badgeClass: 'bg-white/90 text-amber-800 border border-amber-200/80 backdrop-blur-md dark:bg-[#080808]/85 dark:text-amber-300 dark:border-amber-400/35',
    borderClass: 'hover:border-amber-500/60',
    iconBgClass: 'bg-amber-500 text-slate-950',
    whatItMeans:
      'Milestone-driven industry projects where approved students submit deliverables and receive iterative feedback from assigned industry mentors.',
    whatStudentsLearn: [
      'Breaking down real problem statements into milestones',
      'Versioned deliverable submissions and technical reporting',
      'Incorporating mentor review feedback into final outputs',
    ],
    keyBenefits: [
      'Tracked milestone completion and mentor evaluations',
      'Completed projects feed directly into the Exposure Passport',
    ],
    illustrativeExample:
      'Illustrative example: Building a vibration telemetry baseline classifier across staged milestones with mentor code and report reviews.',
  },
  {
    id: 'supervised-equipment-usage',
    title: 'Supervised Equipment Usage',
    shortDesc: 'Controlled access to specialized laboratory or industrial instrumentation under safety oversight.',
    image: supervisedEquipmentImg,
    imageAlt: 'Research engineer wearing safety glasses operating PLC-controlled industrial equipment',
    icon: Cpu,
    badgeClass: 'bg-white/90 text-rose-800 border border-rose-200/80 backdrop-blur-md dark:bg-[#080808]/85 dark:text-rose-300 dark:border-rose-400/35',
    borderClass: 'hover:border-rose-500/60',
    iconBgClass: 'bg-rose-600 text-white',
    whatItMeans:
      'Scheduled, safety-checked sessions allowing students to operate specialized industry or testing equipment under qualified supervision.',
    whatStudentsLearn: [
      'Safe setup, operation, and shutdown of specialized hardware',
      'Measurement accuracy, safety consent, and compliance',
      'Interpreting real instrumentation outputs',
    ],
    keyBenefits: [
      'Access to equipment unavailable in standard college labs',
      'Safety consent tracking and verified session attendance',
    ],
    illustrativeExample:
      'Illustrative example: A supervised bench session operating calibrated telemetry test rigs under safety-consent compliance.',
  },
]

export const STAKEHOLDERS = [
  {
    title: 'Students',
    summary: 'Discover opportunities, gain practical experience and build verified credentials.',
    details: [
      'Browse published opportunities and apply to live projects',
      'Track QR-verified attendance, assessments, and certificates',
      'Export official PDFs and share privacy-masked Passports',
    ],
    icon: GraduationCap,
    accentClass: 'hover:border-blue-500/60',
    iconBgClass: 'bg-blue-100 text-blue-700 dark:bg-blue-500/20 dark:text-blue-300',
  },
  {
    title: 'Colleges',
    summary: 'Coordinate industry exposure, monitor participation and review assessments.',
    details: [
      'Manage departments, faculty coordinators, and student verification',
      'Nominate students, submit bookings, and send custom requests',
      'Review and approve industry assessments before publication',
    ],
    icon: Building2,
    accentClass: 'hover:border-emerald-500/60',
    iconBgClass: 'bg-emerald-100 text-emerald-700 dark:bg-emerald-500/20 dark:text-emerald-300',
  },
  {
    title: 'Industries',
    summary: 'Publish opportunities, manage participants and evaluate practical skills.',
    details: [
      'Publish scheduled sessions, projects, and custom workshop proposals',
      'Verify attendance via dual QR passes and finalize rosters',
      'Publish assessments and issue verifiable completion certificates',
    ],
    icon: Factory,
    accentClass: 'hover:border-violet-500/60',
    iconBgClass: 'bg-violet-100 text-violet-700 dark:bg-violet-500/20 dark:text-violet-300',
  },
  {
    title: 'Platform Administrator',
    summary: 'Oversee platform operations, organizational verification and governance.',
    details: [
      'Verify college and industry registrations and evidence documents',
      'Monitor live projects, custom requests, and review moderation',
      'Manage subscriptions and inspect platform audit logs',
    ],
    icon: ShieldCheck,
    accentClass: 'hover:border-amber-500/60',
    iconBgClass: 'bg-amber-100 text-amber-800 dark:bg-amber-500/20 dark:text-amber-300',
  },
]

export const WORKFLOW_STEPS = [
  {
    step: 1,
    title: 'Discover opportunities',
    description: 'Browse verified industrial visits, training, shadowing, projects, and equipment sessions.',
    icon: Compass,
    badgeClass: 'bg-blue-600 text-white',
  },
  {
    step: 2,
    title: 'Submit participation request',
    description: 'Verified students request seats or apply to live industry projects.',
    icon: Send,
    badgeClass: 'bg-emerald-600 text-white',
  },
  {
    step: 3,
    title: 'College review or nomination',
    description: 'Faculty coordinators or college admins review and nominate eligible students where applicable.',
    icon: UserCheck,
    badgeClass: 'bg-violet-600 text-white',
  },
  {
    step: 4,
    title: 'Industry approval and booking',
    description: 'Colleges submit institutional bookings and industries confirm seats and schedules.',
    icon: CalendarCheck,
    badgeClass: 'bg-amber-500 text-slate-950',
  },
  {
    step: 5,
    title: 'Attendance verification',
    description: 'Supervisors verify attendance via QR passes and admins finalize post-session records.',
    icon: QrCode,
    badgeClass: 'bg-rose-600 text-white',
  },
  {
    step: 6,
    title: 'Industry assessment & review',
    description: 'Mentors evaluate skills and colleges review assessments before official publication.',
    icon: FileCheck2,
    badgeClass: 'bg-blue-600 text-white',
  },
  {
    step: 7,
    title: 'Certificate issuance',
    description: 'Industries issue official PDF certificates with public serial verification.',
    icon: Award,
    badgeClass: 'bg-emerald-600 text-white',
  },
  {
    step: 8,
    title: 'Digital Exposure Passport',
    description: 'Verified exposures, skills, and certificates compile into a shareable Passport.',
    icon: ShieldCheck,
    badgeClass: 'bg-violet-600 text-white',
  },
]
