package com.exposync.student;

import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;

public interface StudentOperations {
    StudentOverview overview(long actorId);
    StudentProfile profile(long actorId);
}
