import type {
  AssessmentEvaluationFormValues,
  AssessmentFilterParams,
  AssessmentFormValues,
  AssessmentPage,
  AssessmentServiceResult,
  CollegeAssessmentMonitorRecord,
  IndustryAssessmentCandidate,
  IndustryAssessmentItem,
  StudentAssessment,
} from '../types/assessment'
import type { AssessmentSubmissionFormValues } from '../types/assessment'
import type { CollegeDepartmentOption } from '../types/request'
import { fetchCollegeDepartmentsForRequests } from './requestService'

const PENDING_ASSESSMENT_API =
  'Assessment management, grading and result publication backend endpoints are not available yet on origin/feature/backend. Live assessments, evaluations and publication remain disabled until Developer 1 implements them.'

/**
 * Confirmed backend API: GET /api/v1/college/departments (CollegeController.java).
 */
export async function fetchCollegeDepartmentsForAssessments(): Promise<CollegeDepartmentOption[]> {
  return fetchCollegeDepartmentsForRequests()
}

export async function listStudentAssessments(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<AssessmentPage<StudentAssessment>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ASSESSMENT_API,
  }
}

export async function submitStudentAssessment(
  assessmentId: number,
  values: AssessmentSubmissionFormValues,
): Promise<AssessmentServiceResult<void>> {
  void assessmentId
  void values
  return {
    status: 'unavailable',
    reason: 'Assessment submission is disabled until Developer 1 implements the Assessment Submission API.',
  }
}

export async function listIndustryAssessments(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<AssessmentPage<IndustryAssessmentItem>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ASSESSMENT_API,
  }
}

export async function createIndustryAssessment(
  values: AssessmentFormValues,
): Promise<AssessmentServiceResult<IndustryAssessmentItem>> {
  void values
  return {
    status: 'unavailable',
    reason: 'Creating assessments is disabled until Developer 1 implements the Industry Assessment API.',
  }
}

export async function listAssessmentCandidates(
  assessmentId: number,
): Promise<AssessmentServiceResult<IndustryAssessmentCandidate[]>> {
  void assessmentId
  return {
    status: 'unavailable',
    reason: PENDING_ASSESSMENT_API,
  }
}

export async function saveDraftAssessmentEvaluation(
  assessmentId: number,
  candidateId: number,
  values: AssessmentEvaluationFormValues,
  rubricScores: Record<number, string>,
): Promise<AssessmentServiceResult<void>> {
  void assessmentId
  void candidateId
  void values
  void rubricScores
  return {
    status: 'unavailable',
    reason: 'Saving draft evaluations is disabled until Developer 1 implements the Assessment Grading API.',
  }
}

export async function publishAssessmentResults(
  assessmentId: number,
  reason: string,
): Promise<AssessmentServiceResult<void>> {
  void assessmentId
  void reason
  return {
    status: 'unavailable',
    reason: 'Publishing assessment results is disabled until Developer 1 implements the Result Publication API.',
  }
}

export async function listCollegeAssessmentMonitoring(
  filters: AssessmentFilterParams,
): Promise<AssessmentServiceResult<AssessmentPage<CollegeAssessmentMonitorRecord>>> {
  void filters
  return {
    status: 'unavailable',
    reason: PENDING_ASSESSMENT_API,
  }
}
