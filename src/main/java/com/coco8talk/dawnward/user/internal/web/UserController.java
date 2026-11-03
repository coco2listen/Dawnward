package com.coco8talk.dawnward.user.internal.web;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckRole;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.coco8talk.dawnward.common.response.ApiResponse;
import com.coco8talk.dawnward.user.internal.UserConstant;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.user.internal.model.dto.*;
import com.coco8talk.dawnward.user.internal.model.vo.LoginUserVO;
import com.coco8talk.dawnward.user.internal.model.vo.UserForAdminVO;
import com.coco8talk.dawnward.user.internal.model.vo.UserVO;
import com.coco8talk.dawnward.user.internal.service.UserService;
import com.coco8talk.dawnward.common.util.IdUtils;
import com.coco8talk.dawnward.common.util.ObjectMyUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * 用户控制类
 *
 * @author coco8talk
 * @since 2025/6/23 0:55
 */
@Slf4j
@RestController
@RequestMapping("/user")
@Tag(name = "用户相关接口", description = "用户注册、登录、信息维护，以及管理员对用户的增删改查")
public class UserController {
    
    private final UserService userService;
    
    public UserController(UserService userService) {
        this.userService = userService;
    }
    
    /**
     * 用户注册功能
     *
     * @param registerUserDTO 用户注册信息
     * @return 用户 id
     */
    @PostMapping("/register")
    @Operation(operationId = "userRegister",
        summary = "用户注册", description = "用户注册功能；返回：用户 id")
    public ApiResponse<Long> userRegister(@RequestBody @Valid RegisterUserDTO registerUserDTO) {
        log.info("用户注册请求: {}", registerUserDTO);
        return userService.userRegister(registerUserDTO);
    }
    
    /**
     * 用户登录功能
     *
     * @param loginUserDTO 用户登录信息
     * @return 脱敏用户信息（LoginUserVO）
     */
    @PostMapping("/login")
    @Operation(operationId = "userLogin",
        summary = "用户登录", description = "用户登录功能；返回：脱敏用户信息（LoginUserVO）")
    public ApiResponse<LoginUserVO> userLogin(@RequestBody @Valid LoginUserDTO loginUserDTO) {
        log.info("用户登录请求: {}", loginUserDTO);
        return userService.userLogin(loginUserDTO);
    }
    
    /**
     * 用户退出登录态
     *
     * @return 处理结果
     */
    @PostMapping("/logout")
    @Operation(operationId = "userLogout",
        summary = "注销用户", description = "用户退出登录态；返回：处理结果")
    public ApiResponse<Void> userLogout() {
        log.info("用户注销请求");
        return userService.userLogout();
    }
    
    /**
     * 管理员创建用户（管理员）
     *
     * @param createUserDTO 创建的用户信息
     * @return 携带用户 id 的响应结果
     */
    @PostMapping("/admin")
    @Operation(operationId = "adminCreateUser",
        summary = "添加用户（管理员）", description = "管理员创建用户（管理员）；返回：携带用户 id 的响应结果")
    @SaCheckRole(UserConstant.ADMIN_USER_ROLE)
    public ApiResponse<Long> adminCreateUser(@RequestBody @Valid CreateUserDTO createUserDTO) {
        log.info("管理员创建用户请求: {}", createUserDTO);
        return userService.adminCreateUser(createUserDTO);
    }
    
    /**
     * 管理员根据用户id删除用户（管理员）
     *
     * @param deleteUserDTO 包含用户Id的请求参数封装类
     * @return 删除结果 成功-true
     */
    @DeleteMapping("/admin")
    @Operation(operationId = "adminDeleteUser",
        summary = "删除用户（管理员）", description = "管理员根据用户id删除用户（管理员）；返回：删除结果 成功-true")
    @SaCheckRole(UserConstant.ADMIN_USER_ROLE)
    public ApiResponse<Void> adminDeleteUser(@RequestBody @Valid DeleteUserDTO deleteUserDTO) {
        log.info("管理员删除用户请求: {}", deleteUserDTO);
        return userService.adminDeleteUser(deleteUserDTO);
    }
    
    /**
     * 管理员更新用户信息（管理员）
     *
     * @param adminEditUserDTO 更新的内容参数封装类
     * @return 更新结果
     */
    @PutMapping("/admin")
    @Operation(operationId = "adminEditUser",
        summary = "更新用户（管理员）", description = "管理员更新用户信息（管理员）；返回：更新结果")
    @SaCheckRole(UserConstant.ADMIN_USER_ROLE)
    public ApiResponse<Void> adminEditUser(@RequestBody @Valid AdminEditUserDTO adminEditUserDTO) {
        log.info("管理员编辑用户请求: {}", adminEditUserDTO);
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(adminEditUserDTO, ErrorCode.BAD_REQUEST, "请输入修改信息");
        return userService.adminEditUser(adminEditUserDTO);
    }
    
    /**
     * 编辑用户自己的信息
     *
     * @param editSelfDTO 需要编辑的信息
     * @return 编辑结果 true-成功
     */
    @PutMapping("/me")
    @Operation(operationId = "userEditSelf",
        summary = "编辑用户", description = "编辑用户自己的信息；返回：编辑结果 true-成功")
    @SaCheckLogin
    public ApiResponse<Void> userEditSelf(@RequestBody @Valid EditSelfDTO editSelfDTO) {
        log.info("用户编辑自己的信息请求: {}", editSelfDTO);
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(editSelfDTO, ErrorCode.BAD_REQUEST, "请正确输入需要修改的信息");
        return userService.userEditSelf(editSelfDTO);
    }
    
    /**
     * 用户编辑自己的用户密码
     *
     * @param editOwnPasswordDTO 参数封装类，包含新的用户密码
     * @return 如有错误抛出异常
     */
    @PutMapping("/me/password")
    @Operation(operationId = "userEditOwnPassword",
        summary = "修改密码", description = "用户编辑自己的用户密码；返回：如有错误抛出异常")
    @SaCheckLogin
    public ApiResponse<Void> userEditOwnPassword(@RequestBody @Valid EditOwnPasswordDTO editOwnPasswordDTO) {
        log.info("用户编辑自己的密码请求: {}", editOwnPasswordDTO);
        return userService.userEditOwnPassword(editOwnPasswordDTO);
    }
    
    /**
     * 根据用户id查询用户详细信息（仅管理员）
     *
     * @param userIdStr 查询用户的Id（字符串形式，避免大数精度丢失）
     * @return 用户详细信息
     */
    @GetMapping("/admin/{userId}")
    @Operation(operationId = "adminQueryUserById",
        summary = "获取用户（管理员）", description = "根据用户id查询用户详细信息（仅管理员）；返回：用户详细信息")
    @SaCheckRole(UserConstant.ADMIN_USER_ROLE)
    public ApiResponse<UserForAdminVO> adminQueryUserById(@Parameter(description = "查询用户的Id（字符串形式，避免大数精度丢失）") @PathVariable("userId") String userIdStr) {
        Long userId = IdUtils.parseId(userIdStr, "用户ID");
        log.info("管理员查询用户信息请求: userId={}", userId);
        return userService.adminQueryUserById(userId);
    }
    
    /**
     * 根据条件分页查询用户（仅管理员）
     *
     * @param queryUserDTO 查询条件
     * @return 查询结果
     */
    @PostMapping("/admin/search")
    @Operation(operationId = "adminQueryUserPage",
        summary = "分页查询（管理员）", description = "根据条件分页查询用户（仅管理员）；返回：查询结果")
    @SaCheckRole(UserConstant.ADMIN_USER_ROLE)
    public ApiResponse<Page<UserForAdminVO>> adminQueryUserPage(@RequestBody @Valid QueryUserDTO queryUserDTO) {
        log.info("管理员分页查询用户请求: {}", queryUserDTO);
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(queryUserDTO, ErrorCode.BAD_REQUEST, "请正确输入查询条件");
        return userService.adminQueryUserPage(queryUserDTO);
    }
    
    /**
     * 获取当前登录用户的脱敏信息
     *
     * @return 当前登录用户 LoginUserVO
     */
    @GetMapping("/me")
    @Operation(operationId = "currentUser",
        summary = "获取当前登录用户", description = "获取当前登录用户的脱敏信息；返回：当前登录用户 LoginUserVO")
    @SaCheckLogin
    public ApiResponse<LoginUserVO> currentUser() {
        return userService.getCurrentLoginUser();
    }

    /**
     * 根据用户id查询用户脱敏信息
     *
     * @param userIdStr 查询用户的Id（字符串形式，避免大数精度丢失）
     * @return 用户脱敏信息
     */
    @GetMapping("/{userId}")
    @Operation(operationId = "queryUserById",
        summary = "获取用户", description = "根据用户id查询用户脱敏信息；返回：用户脱敏信息")
    public ApiResponse<UserVO> queryUserById(@Parameter(description = "查询用户的Id（字符串形式，避免大数精度丢失）") @PathVariable("userId") String userIdStr) {
        Long userId = IdUtils.parseId(userIdStr, "用户ID");
        log.info("查询用户信息请求: userId={}", userId);
        return userService.queryUserById(userId);
    }
    
    /**
     * 根据条件分页查询用户脱敏信息
     *
     * @param queryUserDTO 查询条件
     * @return 查询结果
     */
    @PostMapping("/search")
    @Operation(operationId = "queryUserPage",
        summary = "分页查询", description = "根据条件分页查询用户脱敏信息；返回：查询结果")
    public ApiResponse<Page<UserVO>> queryUserPage(@RequestBody QueryUserDTO queryUserDTO) {
        log.info("分页查询用户请求: {}", queryUserDTO);
        ObjectMyUtil.throwIfAllFieldsAreEmptyOrBlank(queryUserDTO, ErrorCode.BAD_REQUEST, "请输入合法的查询条件");
        return userService.queryUserPage(queryUserDTO);
    }
}
