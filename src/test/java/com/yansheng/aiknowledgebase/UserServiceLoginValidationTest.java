package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.dto.LoginDTO;
import com.yansheng.aiknowledgebase.entity.UserEntity;
import com.yansheng.aiknowledgebase.exception.BusinessException;
import com.yansheng.aiknowledgebase.mapper.UserMapper;
import com.yansheng.aiknowledgebase.service.impl.UserServiceImpl;
import com.yansheng.aiknowledgebase.utils.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class UserServiceLoginValidationTest {

    private UserMapper userMapper;
    private JwtUtil jwtUtil;
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOperations;
    private UserServiceImpl userService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userMapper = mock(UserMapper.class);
        jwtUtil = mock(JwtUtil.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        userService = new UserServiceImpl(userMapper, jwtUtil, redisTemplate);
    }

    @Test
    void loginShouldRejectNullDtoAndBlankUsernameWithoutTouchingRedis() {
        BusinessException exNull = assertThrows(BusinessException.class, () -> userService.login(null));
        assertEquals("用户名或密码错误", exNull.getMessage());

        LoginDTO nullUsername = new LoginDTO();
        nullUsername.setUsername(null);
        nullUsername.setPassword("secret");
        BusinessException exNullUser = assertThrows(BusinessException.class, () -> userService.login(nullUsername));
        assertEquals("用户名或密码错误", exNullUser.getMessage());

        LoginDTO blankUsername = new LoginDTO();
        blankUsername.setUsername("   ");
        blankUsername.setPassword("secret");
        BusinessException exBlankUser = assertThrows(BusinessException.class, () -> userService.login(blankUsername));
        assertEquals("用户名或密码错误", exBlankUser.getMessage());

        verifyNoInteractions(redisTemplate, userMapper, jwtUtil);
    }

    @Test
    void loginWithNullPasswordShouldIncrementFailCounterAndThrowBusinessException() {
        UserEntity user = new UserEntity();
        user.setId(1L);
        user.setUsername("alice");
        user.setPassword(new BCryptPasswordEncoder().encode("real-secret"));

        when(valueOperations.get("login:fail:alice")).thenReturn(null);
        when(userMapper.getUserByName("alice")).thenReturn(user);
        when(valueOperations.increment("login:fail:alice")).thenReturn(1L);

        LoginDTO dto = new LoginDTO();
        dto.setUsername("alice");
        dto.setPassword(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> userService.login(dto));
        assertEquals("用户名或密码错误", ex.getMessage());
        verify(valueOperations).increment("login:fail:alice");
        verify(redisTemplate).expire("login:fail:alice", 10L, TimeUnit.MINUTES);
        verify(jwtUtil, never()).generateToken(anyLong(), anyString());
    }

    @Test
    void loginWithValidCredentialsShouldClearFailCounterAndReturnToken() {
        UserEntity user = new UserEntity();
        user.setId(7L);
        user.setUsername("alice");
        user.setPassword(new BCryptPasswordEncoder().encode("real-secret"));

        when(valueOperations.get("login:fail:alice")).thenReturn(2);
        when(userMapper.getUserByName("alice")).thenReturn(user);
        when(jwtUtil.generateToken(7L, "alice")).thenReturn("jwt-token-123");

        LoginDTO dto = new LoginDTO();
        dto.setUsername("alice");
        dto.setPassword("real-secret");

        String token = userService.login(dto);

        assertEquals("jwt-token-123", token);
        verify(redisTemplate).delete("login:fail:alice");
        verify(jwtUtil).generateToken(7L, "alice");
    }

    @Test
    void registerShouldRejectNullDtoWithoutNpe() {
        BusinessException ex = assertThrows(BusinessException.class, () -> userService.register(null));
        assertEquals("用户名不能为空", ex.getMessage());
        verify(userMapper, never()).insert(any());
    }
}
