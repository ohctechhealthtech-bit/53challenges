package com.fiftythree.challenges.automation;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobRunRepository extends JpaRepository<JobRunEntity, String> {
  @Query("select r from JobRunEntity r where r.job = :job and r.runKey = :runKey")
  Optional<JobRunEntity> find(@Param("job") String job, @Param("runKey") String runKey);

  @Query("select r from JobRunEntity r where r.runKey = :runKey order by r.createdDate asc")
  List<JobRunEntity> forKey(@Param("runKey") String runKey);
}
