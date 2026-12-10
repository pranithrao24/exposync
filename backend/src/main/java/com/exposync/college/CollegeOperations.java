package com.exposync.college;

import com.exposync.college.CollegeModels.*;

import java.util.List;

public interface CollegeOperations {
    Overview overview(long actorId);
    CollegeProfile profile(long actorId);
    CollegeProfile updateProfile(long actorId, CollegeService.ProfileUpdate update);
    List<Department> departments(long actorId, String search);
    Department createDepartment(long actorId, String name);
    Department renameDepartment(long actorId, long id, String name);
    Department setDepartmentActive(long actorId, long id, boolean active);
    StudentPage students(long actorId, String search, String verificationStatus,
                         Long departmentId, int page, int size);
    StudentDetails student(long actorId, long studentId);
    Student updateStudent(long actorId, long studentId, CollegeService.StudentUpdate update);
    List<Coordinator> coordinators(long actorId, String search);
    void inviteCoordinator(long actorId, CollegeService.CoordinatorInvite invite);
    void moveCoordinator(long actorId, long coordinatorId, long departmentId);
    void setCoordinatorActive(long actorId, long coordinatorId, boolean active);
    void acceptInvitation(String rawToken, String password);
    void approveStudent(long actorId, long studentId, boolean confirmed);
    void rejectStudent(long actorId, long studentId, String reason);
}
