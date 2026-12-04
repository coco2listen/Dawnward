package com.coco8talk.dawnward.question.convert;

import com.coco8talk.dawnward.question.model.dto.CreateQuestionDTO;
import com.coco8talk.dawnward.question.model.dto.EditQuestionDTO;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.model.vo.QuestionForAdminVO;
import com.coco8talk.dawnward.question.api.QuestionForBankVO;
import com.coco8talk.dawnward.question.model.vo.QuestionVO;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 题目相关对象映射接口
 *
 * @author coco8talk
 * @since 2025/6/27 18:47
 **/
@Mapper(unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface QuestionConverter {

    QuestionConverter INSTANCE = Mappers.getMapper(QuestionConverter.class);

    Question addDtoToEntity(CreateQuestionDTO createQuestionDTO);

    Question editDtoToEntity(EditQuestionDTO editQuestionDTO);

    QuestionVO entityToVo(Question questionById);

    QuestionVO copyVo(QuestionVO question);

    QuestionForAdminVO entityToAdminVo(Question question);

    QuestionForBankVO entityToForBankVo(Question question);

    List<QuestionForBankVO> entityListToForBankVoList(List<Question> questions);
}
