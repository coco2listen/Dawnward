package com.coco8talk.dawnward.user.service.impl;

import at.favre.lib.crypto.bcrypt.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.coco8talk.dawnward.auth.api.AuthSessionApi;
import com.coco8talk.dawnward.auth.api.MembershipAuthorizer;
import com.coco8talk.dawnward.auth.api.SessionUserDTO;
import com.coco8talk.dawnward.auth.api.UserRoleEnums;
import com.coco8talk.dawnward.common.constant.CommonConstant;
import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.exception.ThrowUtils;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.common.util.ClientUtil;
import com.coco8talk.dawnward.common.util.DtoValidationUtil;
import com.coco8talk.dawnward.common.util.ObjectMyUtil;
import com.coco8talk.dawnward.common.util.QueryWrapperUtil;
import com.coco8talk.dawnward.user.api.UserDeletionCleaner;
import com.coco8talk.dawnward.user.constant.UserConstant;
import com.coco8talk.dawnward.user.convert.UserConverter;
import com.coco8talk.dawnward.user.model.dto.*;
import com.coco8talk.dawnward.user.mapper.UserMapper;
import com.coco8talk.dawnward.user.model.entity.User;
import com.coco8talk.dawnward.user.model.vo.LoginUserVO;
import com.coco8talk.dawnward.user.model.vo.UserForAdminVO;
import com.coco8talk.dawnward.user.model.vo.UserVO;
import com.coco8talk.dawnward.user.service.UserService;
import lombok.extern.slf4j.Slf4j;
import cn.hutool.core.util.StrUtil;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.CollectionUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 用户服务实现类
 *
 * @author coco8talk
 * @description 针对表【user(用户表)】的数据库操作Service实现
 * @createDate 2025-06-22 23:21:20
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserMapper, User>
    implements UserService {
    
    /**
     * 用户查询允许的排序字段：外部字段名 → 固定列
     */
    private static final Map<String, SFunction<User, ?>> SORT_WHITELIST = Map.of(
        "id", User::getId,
        "userName", User::getUserName,
        "userRole", User::getUserRole,
        "createTime", User::getCreateTime,
        "updateTime", User::getUpdateTime);

    private final RedissonClient redissonClient;
    private final AuthSessionApi authSessionApi;
    private final java.util.List<UserDeletionCleaner> deletionCleaners;
    private final MembershipAuthorizer membershipAuthorizer;

    public UserServiceImpl(RedissonClient redissonClient, AuthSessionApi authSessionApi, java.util.List<UserDeletionCleaner> deletionCleaners,
                           MembershipAuthorizer membershipAuthorizer) {
        this.redissonClient = redissonClient;
        this.authSessionApi = authSessionApi;
        this.deletionCleaners = deletionCleaners;
        this.membershipAuthorizer = membershipAuthorizer;
    }
    
    // ========== 用户认证接口 ==========
    
    /**
     * 用户注册
     */
    @Override
    public ApiResponse<Long> userRegister(RegisterUserDTO registerUserDTO) {
        String userAccount = registerUserDTO.getUserAccount();
        String userPassword = registerUserDTO.getUserPassword();
        String checkPassword = registerUserDTO.getCheckPassword();
        
        // 参数校验
        validateUserAccountFormat(userAccount);
        validateUserPasswordFormat(userPassword);
        validateUserPasswordFormat(checkPassword);
        ThrowUtils.throwIfFalse(userPassword.equals(checkPassword), ErrorCode.BAD_REQUEST, "密码不匹配");
        
        return executeWithUserAccountLock(userAccount, () -> {
            // 检查账号唯一性
            validateUserAccountExists(userAccount, true);
            
            // 密码加密
            String encryptedPassword = encryptPassword(userPassword);
            
            // 保存用户
            User userToInsert = new User();
            userToInsert.setUserAccount(userAccount);
            userToInsert.setUserPassword(encryptedPassword);
            userToInsert.setUserRole(UserRoleEnums.NORMAL.getCode());
            boolean saveResult = this.save(userToInsert);
            ThrowUtils.throwIfFalse(saveResult, ErrorCode.INTERNAL_SERVER_ERROR, "数据库写入失败");
            
            return ApiResponse.success(ErrorCode.OK, userToInsert.getId());
        });
    }
    
    /**
     * 用户登录
     */
    @Override
    public ApiResponse<LoginUserVO> userLogin(LoginUserDTO loginUserDTO) {
        String userAccount = loginUserDTO.getUserAccount();
        String userPassword = loginUserDTO.getUserPassword();
        
        // 参数校验
        validateUserAccountFormat(userAccount);
        validateUserPasswordFormat(userPassword);
        
        // 检查用户是否存在
        User userFromDb = this.validateUserAccountExists(userAccount, false);
        
        // 验证密码
        assert userFromDb != null;
        boolean isPasswordValid = verifyPassword(userPassword, userFromDb.getUserPassword());
        ThrowUtils.throwIfFalse(isPasswordValid, ErrorCode.BAD_REQUEST, "账号或密码错误");
        
        // 设置新会话
        SessionUserDTO sessionUserDTO = UserConverter.INSTANCE.entityToSessionDto(userFromDb);
        StpUtil.login(userFromDb.getId(), ClientUtil.getRequestDevice());
        authSessionApi.login(sessionUserDTO);
        
        // 返回脱敏信息
        LoginUserVO loginUserVO = UserConverter.INSTANCE.entityToLoginVo(userFromDb);
        loginUserVO.setValidMember(membershipAuthorizer.isActiveMember(userFromDb.getId()));
        return ApiResponse.success(ErrorCode.OK, loginUserVO);
    }
    
    /**
     * 用户退出登录
     */
    @Override
    public ApiResponse<Void> userLogout() {
        authSessionApi.currentSession();
        authSessionApi.logout();
        return ApiResponse.success(ErrorCode.OK);
    }
    
    // ========== 管理员接口 ==========
    
    /**
     * 创建用户（管理员）
     */
    @Override
    public ApiResponse<Long> adminCreateUser(CreateUserDTO createUserDTO) {
        String userAccount = createUserDTO.getUserAccount();
        
        // 参数校验
        validateUserAccountFormat(userAccount);
        validateUserPasswordFormat(createUserDTO.getUserPassword());
        validateUserNameFormat(createUserDTO.getUserName());
        validateUserRoleFormat(createUserDTO.getUserRole());
        validateUserAccountExists(userAccount, true);
        
        return executeWithUserAccountLock(userAccount, () -> {
            // 再次检查账号唯一性
            validateUserAccountExists(userAccount, true);
            
            // 加密管理员指定的初始密码
            String encryptedPassword = encryptPassword(createUserDTO.getUserPassword());
            
            // 保存用户
            User userToInsert = UserConverter.INSTANCE.addDtoToEntity(createUserDTO);
            userToInsert.setUserPassword(encryptedPassword);
            if (userToInsert.getUserRole() == null) {
                userToInsert.setUserRole(UserRoleEnums.NORMAL.getCode());
            }
            boolean saveResult = this.save(userToInsert);
            ThrowUtils.throwIfFalse(saveResult, ErrorCode.INTERNAL_SERVER_ERROR, "数据库写入失败");
            
            return ApiResponse.success(ErrorCode.OK, userToInsert.getId());
        });
    }
    
    /**
     * 删除用户（管理员）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Void> adminDeleteUser(DeleteUserDTO deleteUserDTO) {
        // 检查用户是否存在
        Long userId = deleteUserDTO.getId();
        DtoValidationUtil.validateEntityExists(userId, this, "用户");

        // 先确认数据库删除成功，失败则不做任何后续清理
        boolean deleteResult = this.removeById(userId);
        ThrowUtils.throwIfFalse(deleteResult, ErrorCode.INTERNAL_SERVER_ERROR, "从数据库删除失败");

        // 会话注销失败必须让删除整体回滚，避免出现“用户已删除但旧令牌仍有效”的状态
        authSessionApi.logoutById(userId);

        // 外部头像不属于数据库事务：提交后独立清理，失败只记录日志，不影响删除结果
        runAfterCommit(() -> deletionCleaners.forEach(c -> {
            try {
                c.onUserDeleted(userId);
            } catch (Exception e) {
                log.error("用户删除后清理关联数据失败，userId={}，cleaner={}", userId, c.getClass().getSimpleName(), e);
            }
        }));

        return ApiResponse.success(ErrorCode.OK);
    }

    private static void runAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
    
    /**
     * 编辑用户（管理员）
     */
    @Override
    public ApiResponse<Void> adminEditUser(AdminEditUserDTO adminEditUserDTO) {
        // 参数校验
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(adminEditUserDTO, ErrorCode.BAD_REQUEST, "请正确输入需要修改的信息");
        String newUserName = adminEditUserDTO.getUserName();
        validateUserNameFormat(newUserName);
        Integer newUserRole = adminEditUserDTO.getUserRole();
        validateUserRoleFormat(newUserRole);
        String newUserProfile = adminEditUserDTO.getUserProfile();
        validateUserProfileFormat(newUserProfile);
        String newUserAvatar = adminEditUserDTO.getUserAvatar();

        // 检查用户是否存在
        Long userId = adminEditUserDTO.getId();
        User oldUser = DtoValidationUtil.validateEntityExists(userId, this, "用户");
        
        // 剔除与旧值相同的字段，仅保留有变化的字段
        if (newUserName != null && newUserName.equals(oldUser.getUserName())) {
            adminEditUserDTO.setUserName(null);
        }
        if (newUserRole != null && newUserRole.equals(oldUser.getUserRole())) {
            adminEditUserDTO.setUserRole(null);
        }
        if (newUserProfile != null && newUserProfile.equals(oldUser.getUserProfile())) {
            adminEditUserDTO.setUserProfile(null);
        }
        if (newUserAvatar != null && newUserAvatar.equals(oldUser.getUserAvatar())) {
            adminEditUserDTO.setUserAvatar(null);
        }
        boolean hasChanges = adminEditUserDTO.getUserName() != null
            || adminEditUserDTO.getUserRole() != null
            || adminEditUserDTO.getUserProfile() != null
            || adminEditUserDTO.getUserAvatar() != null;
        ThrowUtils.throwIfFalse(hasChanges, ErrorCode.BAD_REQUEST, "用户信息未发生变化");

        // 更新用户
        User userToDb = UserConverter.INSTANCE.adminEditDtoToEntity(adminEditUserDTO);
        // 编辑时间只记录资料字段（名称、头像、简介）的人工修改；仅改角色不刷新
        boolean profileChanged = adminEditUserDTO.getUserName() != null
            || adminEditUserDTO.getUserProfile() != null
            || adminEditUserDTO.getUserAvatar() != null;
        if (profileChanged) {
            userToDb.setEditTime(LocalDateTime.now());
        }
        boolean updateResult = this.updateById(userToDb);
        ThrowUtils.throwIfFalse(updateResult, ErrorCode.INTERNAL_SERVER_ERROR, "更新数据库失败");

        // 更新会话信息；修改他人角色时注销其会话，旧角色不再参与权限判断
        Long editUserId = adminEditUserDTO.getId();
        if (authSessionApi.isCurrentUser(editUserId)) {
            User newUser = this.getById(editUserId);
            SessionUserDTO sessionUserDTO = UserConverter.INSTANCE.entityToSessionDto(newUser);
            authSessionApi.updateSession(sessionUserDTO);
        } else if (adminEditUserDTO.getUserRole() != null) {
            authSessionApi.logoutById(editUserId);
        }

        return ApiResponse.success(ErrorCode.OK);
    }
    
    // ========== 用户接口 ==========
    
    /**
     * 编辑用户信息（自己）
     */
    @Override
    public ApiResponse<Void> userEditSelf(EditSelfDTO editSelfDTO) {
        // 参数校验
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(editSelfDTO, ErrorCode.BAD_REQUEST, "请正确输入需要修改的信息");
        validateUserNameFormat(editSelfDTO.getUserName());
        validateUserProfileFormat(editSelfDTO.getUserProfile());
        validateUserPhoneNumberFormat(editSelfDTO.getPhoneNumber());
        validatedUserEmailFormat(editSelfDTO.getEmail());
        validateUserGradeFormat(editSelfDTO.getGrade());
        validateUserWorkExperience(editSelfDTO.getWorkExperience());
        validateUserExpertiseDirection(editSelfDTO.getExpertiseDirection());
        
        // 更新用户信息
        User userToDb = UserConverter.INSTANCE.editDtoToEntity(editSelfDTO);
        Long currentUserId = authSessionApi.currentSession().getId();
        userToDb.setId(currentUserId);
        userToDb.setEditTime(LocalDateTime.now());
        boolean updateResult = this.updateById(userToDb);
        ThrowUtils.throwIfFalse(updateResult, ErrorCode.INTERNAL_SERVER_ERROR, "更新数据库失败");
        
        // 更新会话信息
        User newUser = this.getById(currentUserId);
        SessionUserDTO sessionUserDTO = UserConverter.INSTANCE.entityToSessionDto(newUser);
        authSessionApi.updateSession(sessionUserDTO);

        return ApiResponse.success(ErrorCode.OK);
    }
    
    /**
     * 修改密码（自己）
     */
    @Override
    public ApiResponse<Void> userEditOwnPassword(EditOwnPasswordDTO editOwnPasswordDTO) {
        // 参数校验
        validateUserPasswordFormat(editOwnPasswordDTO.getPassword());
        validateUserPasswordFormat(editOwnPasswordDTO.getCheckPassword());
        
        String newPassword = editOwnPasswordDTO.getPassword();
        ThrowUtils.throwIfFalse(
            newPassword.equals(editOwnPasswordDTO.getCheckPassword()),
            ErrorCode.BAD_REQUEST,
            "两次密码输入不一致");
        
        // 获取当前用户
        SessionUserDTO currentUserSession = authSessionApi.currentSession();
        User currentUser = this.getById(currentUserSession.getId());
        ThrowUtils.throwIfNull(currentUser, ErrorCode.BAD_REQUEST, "数据库中不存在当前用户信息");
        String userPassword = currentUser.getUserPassword();
        
        // 检查新旧密码是否一致
        boolean isSamePassword = verifyPassword(newPassword, userPassword);
        ThrowUtils.throwIfTrue(isSamePassword, ErrorCode.BAD_REQUEST, "新密码与旧密码不可相同");
        
        // 密码加密
        String encryptedPassword = encryptPassword(newPassword);
        
        // 更新密码
        User userToDb = new User();
        userToDb.setId(currentUser.getId());
        userToDb.setUserPassword(encryptedPassword);
        
        boolean updateResult = this.updateById(userToDb);
        ThrowUtils.throwIfFalse(updateResult, ErrorCode.INTERNAL_SERVER_ERROR, "更新数据库失败");
        
        return ApiResponse.success(ErrorCode.OK);
    }
    
    // ========== 查询接口 ==========
    
    /**
     * 根据ID查询用户（管理员）
     */
    @Override
    public ApiResponse<UserForAdminVO> adminQueryUserById(Long userId) {
        // 检查用户是否存在
        User userFromDb = DtoValidationUtil.validateEntityExists(userId, this, "用户");
        
        // 转换为VO
        UserForAdminVO userForAdminVO = UserConverter.INSTANCE.entityToForAdminVo(userFromDb);
        return ApiResponse.success(ErrorCode.OK, userForAdminVO);
    }
    
    /**
     * 根据ID查询用户
     */
    @Override
    public ApiResponse<UserVO> queryUserById(Long userId) {
        // 检查用户是否存在
        User userFromDb = DtoValidationUtil.validateEntityExists(userId, this, "用户");
        
        // 转换为VO
        UserVO userVO = UserConverter.INSTANCE.entityToVo(userFromDb);
        return ApiResponse.success(ErrorCode.OK, userVO);
    }
    
    /**
     * 分页查询用户（管理员）
     */
    @Override
    public ApiResponse<Page<UserForAdminVO>> adminQueryUserPage(QueryUserDTO queryUserDTO) {
        // 参数校验
        DtoValidationUtil.validatePageCurrentFormat(queryUserDTO.getCurrent());
        DtoValidationUtil.validatePageSizeFormat(queryUserDTO.getPageSize());
        
        // 创建查询条件
        LambdaQueryWrapper<User> wrapper = createQueryUserWrapper(queryUserDTO);
        
        // 执行查询
        Page<User> userPage = this.page(new Page<>(queryUserDTO.getCurrent(), queryUserDTO.getPageSize()), wrapper);
        if (CollectionUtils.isEmpty(userPage.getRecords())) {
            return ApiResponse.fail(ErrorCode.BAD_REQUEST, "根据当前条件未查询出用户");
        }
        
        // 转换为VO
        Page<UserForAdminVO> userForAdminVoPage = UserConverter.INSTANCE.entityPageToForAdminVoPage(userPage);
        return ApiResponse.success(ErrorCode.OK, userForAdminVoPage);
    }
    
    /**
     * 分页查询用户
     */
    @Override
    public ApiResponse<Page<UserVO>> queryUserPage(QueryUserDTO queryUserDTO) {
        // 调用管理员查询方法
        ApiResponse<Page<UserForAdminVO>> pageResult = this.adminQueryUserPage(queryUserDTO);
        if (pageResult.getCode() != ErrorCode.OK.getCode()) {
            return ApiResponse.error(pageResult.getCode(), pageResult.getMessage());
        }
        Page<UserForAdminVO> adminQueryPage = pageResult.getData();
        // 将管理员查询结果转换为普通用户VO
        Page<UserVO> userVoPage = UserConverter.INSTANCE.entityPageToVoPage(adminQueryPage);
        return ApiResponse.success(ErrorCode.OK, userVoPage);
    }

    @Override
    public ApiResponse<LoginUserVO> getCurrentLoginUser() {
        Long currentUserId = authSessionApi.currentSession().getId();
        User user = this.getById(currentUserId);
        ThrowUtils.throwIfNull(
            user, ErrorCode.UNAUTHORIZED, "登录态无效");
        LoginUserVO vo = UserConverter.INSTANCE.entityToLoginVo(user);
        vo.setValidMember(membershipAuthorizer.isActiveMember(currentUserId));
        return ApiResponse.success(ErrorCode.OK, vo);
    }
    
    // ========== 私有方法 ==========
    
    /**
     * 使用分布式锁执行用户账号相关操作
     */
    private <T> T executeWithUserAccountLock(String userAccount, UserAccountLockCallback<T> callback) {
        RLock lock = redissonClient.getLock(CommonConstant.USER_ACCOUNT_LOCK_PREFIX + userAccount);
        try {
            boolean isLocked = lock.tryLock(CommonConstant.LOCK_WAIT_TIME_SECONDS, TimeUnit.SECONDS);
            ThrowUtils.throwIfFalse(isLocked, ErrorCode.TOO_MANY_REQUESTS, "当前请求过多，请稍后再试");
            
            return callback.execute();
        } catch (InterruptedException e) {
            throw new BusinessException(ErrorCode.REQUEST_TIMEOUT.getCode(), "线程中断");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
    
    /**
     * 用户账号锁回调接口
     */
    @FunctionalInterface
    private interface UserAccountLockCallback<T> {
        /**
         * 执行被锁定的操作
         *
         * @return 操作结果
         */
        T execute();
    }
    
    /**
     * 密码加密
     */
    private String encryptPassword(String password) {
        try {
            return BCrypt.withDefaults().hashToString(CommonConstant.BCRYPT_ROUNDS, password.toCharArray());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR.getCode(), "密码加密失败");
        }
    }
    
    /**
     * 验证密码
     */
    private boolean verifyPassword(String password, String hashedPassword) {
        try {
            BCrypt.Result verifyResult = BCrypt.verifyer().verify(password.toCharArray(), hashedPassword);
            return verifyResult.verified;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR.getCode(), "密码验证失败");
        }
    }
    
    /**
     * 创建查询条件
     */
    private LambdaQueryWrapper<User> createQueryUserWrapper(QueryUserDTO queryUserDTO) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        
        // 根据用户ID查询
        Long userId = queryUserDTO.getId();
        if (userId != null) {
            wrapper.eq(User::getId, userId);
        }
        
        // 根据用户名称查询
        String userName = queryUserDTO.getUserName();
        if (StrUtil.isNotBlank(userName)) {
            wrapper.like(User::getUserName, userName);
        }
        
        // 根据用户权限查询
        Integer userRole = queryUserDTO.getUserRole();
        if (userRole != null) {
            wrapper.eq(User::getUserRole, userRole);
        }
        
        // 应用排序条件
        return QueryWrapperUtil.applySorting(wrapper, queryUserDTO.getSortField(), queryUserDTO.getSortOrder(), SORT_WHITELIST);
    }
    
    // ========== 校验方法 ==========
    
    /**
     * 验证用户账号是否存在
     */
    private User validateUserAccountExists(String userAccount, boolean isRegister) {
        ThrowUtils.throwIfBlank(userAccount, ErrorCode.BAD_REQUEST, "用户账号不能为空");
        
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(User::getUserAccount, userAccount);
        User userFromDb = this.getOne(wrapper);
        
        if (isRegister) {
            // 注册时检查账号是否已存在
            ThrowUtils.throwIfNotNull(userFromDb, ErrorCode.BAD_REQUEST, "该用户账号已存在，请更换后重试");
            return null;
        } else {
            // 登录时检查账号是否存在
            ThrowUtils.throwIfNull(userFromDb, ErrorCode.BAD_REQUEST, "用户账号不存在");
            return userFromDb;
        }
    }
    
    /**
     * 验证用户账号格式
     */
    private void validateUserAccountFormat(String userAccount) {
        ThrowUtils.throwIfFalse(StrUtil.isNotBlank(userAccount) && userAccount.length() >= UserConstant.USER_ACCOUNT_MIN_LENGTH && userAccount.length() <= UserConstant.USER_ACCOUNT_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "用户账号长度必须在" + UserConstant.USER_ACCOUNT_MIN_LENGTH + "-" + UserConstant.USER_ACCOUNT_MAX_LENGTH + "个字符之间");
        
        // 检查是否包含特殊字符
        Pattern pattern = Pattern.compile(UserConstant.USER_ACCOUNT_FORMAT_REGEX);
        ThrowUtils.throwIfFalse(pattern.matcher(userAccount).matches(),
            ErrorCode.BAD_REQUEST, "用户账号只能包含字母、数字和下划线");
    }
    
    /**
     * 验证用户名格式
     */
    private void validateUserNameFormat(String userName) {
        ThrowUtils.throwIfTrue(StrUtil.isNotBlank(userName) && userName.length() > UserConstant.USER_NAME_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "用户名长度不能超过" + UserConstant.USER_NAME_MAX_LENGTH + "个字符");
    }
    
    /**
     * 验证用户权限格式
     */
    private void validateUserRoleFormat(Integer userRole) {
        if (userRole == null) {
            return;
        }
        
        boolean isValidRole = userRole.equals(UserRoleEnums.ADMIN.getCode()) ||
            userRole.equals(UserRoleEnums.NORMAL.getCode());
        ThrowUtils.throwIfFalse(isValidRole, ErrorCode.BAD_REQUEST, "用户权限不合法");
    }
    
    /**
     * 验证用户密码格式
     */
    private void validateUserPasswordFormat(String userPassword) {
        ThrowUtils.throwIfFalse(StrUtil.isNotBlank(userPassword) && userPassword.length() >= UserConstant.USER_PASSWORD_MIN_LENGTH && userPassword.length() <= UserConstant.USER_PASSWORD_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "用户密码长度必须在" + UserConstant.USER_PASSWORD_MIN_LENGTH + "-" + UserConstant.USER_PASSWORD_MAX_LENGTH + "个字符之间");
    }
    
    /**
     * 验证用户简介格式
     */
    private void validateUserProfileFormat(String profile) {
        ThrowUtils.throwIfTrue(StrUtil.isNotBlank(profile) && profile.length() > UserConstant.USER_PROFILE_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "用户简介长度不能超过" + UserConstant.USER_PROFILE_MAX_LENGTH + "个字符");
    }
    
    /**
     * 验证用户手机号格式
     */
    private void validateUserPhoneNumberFormat(String phoneNumber) {
        if (StrUtil.isBlank(phoneNumber)) {
            return;
        }
        
        Pattern pattern = Pattern.compile(UserConstant.USER_PHONE_FORMAT_REGEX);
        ThrowUtils.throwIfFalse(pattern.matcher(phoneNumber).matches(),
            ErrorCode.BAD_REQUEST, "手机号格式不正确");
    }
    
    /**
     * 验证用户邮箱格式
     */
    private void validatedUserEmailFormat(String email) {
        if (StrUtil.isBlank(email)) {
            return;
        }
        
        Pattern pattern = Pattern.compile(UserConstant.USER_EMAIL_FORMAT_REGEX);
        ThrowUtils.throwIfFalse(pattern.matcher(email).matches(),
            ErrorCode.BAD_REQUEST, "邮箱格式不正确");
    }
    
    /**
     * 验证用户年级格式
     */
    private void validateUserGradeFormat(Integer grade) {
        ThrowUtils.throwIfTrue(grade != null && (grade < UserConstant.USER_GRADE_MIN_VALUE || grade > UserConstant.USER_GRADE_MAX_VALUE),
            ErrorCode.BAD_REQUEST, "用户年级必须在" + UserConstant.USER_GRADE_MIN_VALUE + "-" + UserConstant.USER_GRADE_MAX_VALUE + "之间");
    }
    
    /**
     * 验证用户工作经验格式
     */
    private void validateUserWorkExperience(String workExperience) {
        ThrowUtils.throwIfTrue(StrUtil.isNotBlank(workExperience) && workExperience.length() > UserConstant.USER_WORK_EXPERIENCE_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "工作经验长度不能超过" + UserConstant.USER_WORK_EXPERIENCE_MAX_LENGTH + "个字符");
    }
    
    /**
     * 验证用户专业方向格式
     */
    private void validateUserExpertiseDirection(String expertiseDirection) {
        ThrowUtils.throwIfTrue(StrUtil.isNotBlank(expertiseDirection) && expertiseDirection.length() > UserConstant.USER_EXPERTISE_DIRECTION_MAX_LENGTH,
            ErrorCode.BAD_REQUEST, "专业方向长度不能超过" + UserConstant.USER_EXPERTISE_DIRECTION_MAX_LENGTH + "个字符");
    }
}




