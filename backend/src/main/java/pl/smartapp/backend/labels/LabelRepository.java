package pl.smartapp.backend.labels;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface LabelRepository extends JpaRepository<Label, String> {

    List<Label> findAllByOrderBySortOrderAsc();
}
