package br.com.oliveira.estoque;

import java.util.List;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StaffService {
 private static final String PROFILES = """
  SELECT u.username, u.enabled, a.authority, p.display_name, p.email, p.department, p.avatar
  FROM users u JOIN authorities a ON a.username = u.username
  LEFT JOIN staff_profiles p ON p.username = u.username
  """;

 private final StoreData data;
 private final JdbcUserDetailsManager users;
 private final PasswordEncoder encoder;

 StaffService(StoreData data, JdbcUserDetailsManager users, PasswordEncoder encoder) {
  this.data = data;
  this.users = users;
  this.encoder = encoder;
 }

 record Profile(String username, String name, String role, String email, String department, String avatar, boolean enabled) {}

 Profile profile(String username) {
  return data.db.query(PROFILES + " WHERE u.username=? ORDER BY a.authority",
   (rs, n) -> mapProfile(rs), username).getFirst();
 }

 List<Profile> profiles() {
  return data.db.query(PROFILES + " ORDER BY COALESCE(p.display_name,u.username), u.username",
   (rs, n) -> mapProfile(rs));
 }

 private static Profile mapProfile(java.sql.ResultSet rs) throws java.sql.SQLException {
  String username = rs.getString("username");
  String name = rs.getString("display_name");
  String avatar = rs.getString("avatar");
  return new Profile(username, name == null || name.isBlank() ? username : name,
   rs.getString("authority").replaceFirst("^ROLE_", ""), rs.getString("email"), rs.getString("department"),
   avatar == null ? null : "/avatars/" + avatar, rs.getBoolean("enabled"));
 }

 @Transactional
 public void create(Requests.User request) {
  data.lock();
  if (users.userExists(request.username())) throw BusinessException.conflict("Esse usuário já existe.");
  users.createUser(User.withUsername(request.username()).password(encoder.encode(request.password())).roles(request.role()).build());
  addProfile(request.username(), request.name(), request.email(), request.department(), null);
 }

 void addProfile(String username, String name, String email, String department, String avatar) {
  data.db.update("""
   INSERT INTO staff_profiles(username,display_name,email,department,avatar)
   SELECT ?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM staff_profiles WHERE username=?)
   """, username, CatalogService.text(name), CatalogService.text(email), CatalogService.text(department), avatar, username);
 }
}
