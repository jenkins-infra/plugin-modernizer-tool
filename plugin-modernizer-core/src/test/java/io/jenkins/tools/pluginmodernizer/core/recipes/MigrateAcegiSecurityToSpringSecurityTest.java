package io.jenkins.tools.pluginmodernizer.core.recipes;

import static io.jenkins.tools.pluginmodernizer.core.recipes.DeclarativeRecipesTest.collectRewriteTestDependencies;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openrewrite.java.Assertions.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.J;
import org.openrewrite.test.RewriteTest;

/**
 * Test for {@link MigrateAcegiSecurityToSpringSecurity}.
 */
@Execution(ExecutionMode.CONCURRENT)
public class MigrateAcegiSecurityToSpringSecurityTest implements RewriteTest {

    @Test
    void migrateAcegiToSpringSecurityWhenFooImplementsUserDetails() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                         import java.util.ArrayList;
                         import java.util.List;
                         import org.acegisecurity.Authentication;
                         import org.acegisecurity.GrantedAuthority;
                         import org.acegisecurity.GrantedAuthorityImpl;
                         import org.acegisecurity.providers.AbstractAuthenticationToken;
                         import org.acegisecurity.context.SecurityContextHolder;
                         import org.acegisecurity.AuthenticationException;
                         import org.acegisecurity.AuthenticationManager;
                         import org.acegisecurity.BadCredentialsException;
                         import org.acegisecurity.userdetails.UserDetails;
                         import org.acegisecurity.userdetails.UserDetailsService;
                         import org.acegisecurity.userdetails.UsernameNotFoundException;
                         import jenkins.model.Jenkins;
                         import jenkins.security.SecurityListener;

                         public class Foo implements UserDetails {
                             List<GrantedAuthority> grantedAuthorties = new ArrayList<GrantedAuthority>();
                             @Override
                             public GrantedAuthority[] getAuthorities() {
                                 return new GrantedAuthority[] {
                                     new GrantedAuthorityImpl("ROLE_USER")
                                 };
                             }

                             @Override
                             public String getPassword() {
                                 return "password123";
                             }

                             @Override
                             public String getUsername() {
                                 return "testUser";
                             }

                             @Override
                             public boolean isAccountNonExpired() {
                                 return true;
                             }

                             @Override
                             public boolean isAccountNonLocked() {
                                 return true;
                             }

                             @Override
                             public boolean isCredentialsNonExpired() {
                                 return true;
                             }

                             @Override
                             public boolean isEnabled() {
                                 return true;
                             }
                             public void foo() {
                                 Authentication auth = Jenkins.getAuthentication();
                                 Foo userDetails = new Foo();
                                 SecurityListener.fireAuthenticated(userDetails);
                             }
                         }
                         """,
                        // language=java
                        """

                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.Authentication;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.context.SecurityContextHolder;
                        import org.springframework.security.core.AuthenticationException;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import org.springframework.security.core.userdetails.UserDetailsService;
                        import org.springframework.security.core.userdetails.UsernameNotFoundException;
                        import jenkins.model.Jenkins;
                        import jenkins.security.SecurityListener;
                        import org.springframework.security.authentication.AbstractAuthenticationToken;
                        import java.util.Collection;
                        import org.springframework.security.authentication.AuthenticationManager;
                        import org.springframework.security.authentication.BadCredentialsException;

                        public class Foo implements UserDetails {
                            List<GrantedAuthority> grantedAuthorties = new ArrayList<GrantedAuthority>();
                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                return java.util.Arrays.asList(new SimpleGrantedAuthority("ROLE_USER"));
                            }

                            @Override
                            public String getPassword() {
                                return "password123";
                            }

                            @Override
                            public String getUsername() {
                                return "testUser";
                            }

                            @Override
                            public boolean isAccountNonExpired() {
                                return true;
                            }

                            @Override
                            public boolean isAccountNonLocked() {
                                return true;
                            }

                            @Override
                            public boolean isCredentialsNonExpired() {
                                return true;
                            }

                            @Override
                            public boolean isEnabled() {
                                return true;
                            }
                            public void foo() {
                                Authentication auth = Jenkins.getAuthentication2();
                                Foo userDetails = new Foo();
                                SecurityListener.fireAuthenticated2(userDetails);
                            }
                        }
                        """));
    }

    @Test
    void migrateAcegiToSpringSecurityWhenBarExtendsAbstractAuthenticationToken() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity())
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1)
                            .parser(parser);
                },
                java(
                        // language=java
                        """
                         import org.acegisecurity.Authentication;
                         import org.acegisecurity.GrantedAuthority;
                         import org.acegisecurity.GrantedAuthorityImpl;
                         import org.acegisecurity.providers.AbstractAuthenticationToken;
                         import org.acegisecurity.context.SecurityContextHolder;
                         import org.acegisecurity.AuthenticationException;
                         import org.acegisecurity.AuthenticationManager;
                         import org.acegisecurity.BadCredentialsException;
                         import org.acegisecurity.userdetails.UserDetails;
                         import org.acegisecurity.userdetails.UserDetailsService;
                         import org.acegisecurity.userdetails.UsernameNotFoundException;
                         import jenkins.model.Jenkins;
                         import jenkins.security.SecurityListener;

                         public class Bar extends AbstractAuthenticationToken {
                             Bar() {
                                 System.out.println("Bar");
                             }
                             @Override
                             public GrantedAuthority[] getAuthorities() {
                                 return getName() != null? null : new GrantedAuthority[0];
                             }

                             @Override
                             public Object getCredentials() {
                                 return null;
                             }

                             @Override
                             public Object getPrincipal() {
                                 return getName();
                             }

                             @Override
                             public String getName() {
                                 return null;
                             }
                         }
                         """,
                        // language=java
                        """
                        import org.springframework.security.authentication.AbstractAuthenticationToken;
                        import org.springframework.security.core.Authentication;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.context.SecurityContextHolder;
                        import org.springframework.security.core.AuthenticationException;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import org.springframework.security.core.userdetails.UserDetailsService;
                        import org.springframework.security.core.userdetails.UsernameNotFoundException;
                        import jenkins.model.Jenkins;
                        import jenkins.security.SecurityListener;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import java.util.List;
                        import java.util.Collection;
                        import org.springframework.security.authentication.AuthenticationManager;
                        import org.springframework.security.authentication.BadCredentialsException;

                        public class Bar extends AbstractAuthenticationToken {
                            Bar() {
                                super(null);
                                System.out.println("Bar");
                            }
                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                return getName() != null? null : List.of();
                            }

                            @Override
                            public Object getCredentials() {
                                return null;
                            }

                            @Override
                            public Object getPrincipal() {
                                return getName();
                            }

                            @Override
                            public String getName() {
                                return null;
                            }
                        }
                        """));
    }
    // test to check, not to add duplicate super call
    @Test
    void migrateAcegiToSpringSecurityWhenBarExtendsAbstractAuthenticationTokenWithSuperCall() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity())
                            .expectedCyclesThatMakeChanges(1)
                            .cycles(1)
                            .parser(parser);
                },
                java(
                        // language=java
                        """
                         import org.acegisecurity.Authentication;
                         import org.acegisecurity.GrantedAuthority;
                         import org.acegisecurity.GrantedAuthorityImpl;
                         import org.acegisecurity.providers.AbstractAuthenticationToken;
                         import org.acegisecurity.context.SecurityContextHolder;
                         import org.acegisecurity.AuthenticationException;
                         import org.acegisecurity.AuthenticationManager;
                         import org.acegisecurity.BadCredentialsException;
                         import org.acegisecurity.userdetails.UserDetails;
                         import org.acegisecurity.userdetails.UserDetailsService;
                         import org.acegisecurity.userdetails.UsernameNotFoundException;
                         import jenkins.model.Jenkins;
                         import jenkins.security.SecurityListener;

                         public class Bar extends AbstractAuthenticationToken {
                             Bar() {
                                 super(null);
                                 System.out.println("Bar");
                             }
                             @Override
                             public GrantedAuthority[] getAuthorities() {
                                 return getName() != null? null : new GrantedAuthority[0];
                             }

                             @Override
                             public Object getCredentials() {
                                 return null;
                             }

                             @Override
                             public Object getPrincipal() {
                                 return getName();
                             }

                             @Override
                             public String getName() {
                                 return null;
                             }
                         }
                         """,
                        // language=java
                        """
                        import org.springframework.security.authentication.AbstractAuthenticationToken;
                        import org.springframework.security.core.Authentication;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.context.SecurityContextHolder;
                        import org.springframework.security.core.AuthenticationException;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import org.springframework.security.core.userdetails.UserDetailsService;
                        import org.springframework.security.core.userdetails.UsernameNotFoundException;
                        import jenkins.model.Jenkins;
                        import jenkins.security.SecurityListener;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import java.util.List;
                        import java.util.Collection;
                        import org.springframework.security.authentication.AuthenticationManager;
                        import org.springframework.security.authentication.BadCredentialsException;

                        public class Bar extends AbstractAuthenticationToken {
                            Bar() {
                                super(null);
                                System.out.println("Bar");
                            }
                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                return getName() != null? null : List.of();
                            }

                            @Override
                            public Object getCredentials() {
                                return null;
                            }

                            @Override
                            public Object getPrincipal() {
                                return getName();
                            }

                            @Override
                            public String getName() {
                                return null;
                            }
                        }
                        """));
    }

    @Test
    void migrateLoadUserByUsernameToLoadUserByUsername2ButNotInUserDetailsService() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                         import org.acegisecurity.Authentication;
                         import org.acegisecurity.GrantedAuthority;
                         import org.acegisecurity.GrantedAuthorityImpl;
                         import org.acegisecurity.providers.AbstractAuthenticationToken;
                         import org.acegisecurity.context.SecurityContextHolder;
                         import org.acegisecurity.AuthenticationException;
                         import org.acegisecurity.AuthenticationManager;
                         import org.acegisecurity.BadCredentialsException;
                         import org.acegisecurity.userdetails.UserDetails;
                         import org.acegisecurity.userdetails.UserDetailsService;
                         import org.acegisecurity.userdetails.UsernameNotFoundException;
                         import jenkins.model.Jenkins;
                         import jenkins.security.SecurityListener;
                         import hudson.security.SecurityRealm;

                         public class Bar extends SecurityRealm {
                             @Override
                             public UserDetails loadUserByUsername(String username) {
                                 return null;
                             }
                             @Override
                             public SecurityComponents createSecurityComponents() {
                                new UserDetailsService() {
                                   public UserDetails loadUserByUsername(String username) {
                                       return null;
                                   }
                                };
                             }
                         }
                         """,
                        // language=java
                        """
                        import org.springframework.security.core.Authentication;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.context.SecurityContextHolder;
                        import org.springframework.security.core.AuthenticationException;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import org.springframework.security.core.userdetails.UserDetailsService;
                        import org.springframework.security.core.userdetails.UsernameNotFoundException;
                        import jenkins.model.Jenkins;
                        import jenkins.security.SecurityListener;
                        import hudson.security.SecurityRealm;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.authentication.AbstractAuthenticationToken;
                        import java.util.List;
                        import java.util.Collection;
                        import org.springframework.security.authentication.AuthenticationManager;
                        import org.springframework.security.authentication.BadCredentialsException;

                        public class Bar extends SecurityRealm {
                            @Override
                            public UserDetails loadUserByUsername2(String username) {
                                return null;
                            }
                            @Override
                            public SecurityComponents createSecurityComponents() {
                               new UserDetailsService() {
                                  public UserDetails loadUserByUsername(String username) {
                                      return null;
                                  }
                               };
                            }
                        }
                        """));
    }

    @Test
    void preserveConditionalGetAuthoritiesAndDoNotUseUnrelatedField() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class ConditionalAuthorities implements UserDetails {
                            private final List<GrantedAuthority> unrelatedCache = new ArrayList<>();
                            private final boolean isAdmin;

                            public ConditionalAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                if (isAdmin) {
                                    return new GrantedAuthority[] { new GrantedAuthorityImpl("ROLE_ADMIN") };
                                }
                                return new GrantedAuthority[0];
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class ConditionalAuthorities implements UserDetails {
                            private final List<GrantedAuthority> unrelatedCache = new ArrayList<>();
                            private final boolean isAdmin;

                            public ConditionalAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                if (isAdmin) {
                                    return java.util.Arrays.asList(new SimpleGrantedAuthority("ROLE_ADMIN"));
                                }
                                return List.of();
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void migrateFieldBackedGetAuthoritiesToCollection() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class FieldBackedAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class FieldBackedAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                return authorities;
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void migrateDynamicallyBuiltGetAuthoritiesWithoutDiscardingLogic() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class DynamicAuthorities implements UserDetails {
                            private final List<GrantedAuthority> unrelated = new ArrayList<>();
                            private final List<String> roles;

                            public DynamicAuthorities(List<String> roles) {
                                this.roles = roles;
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                List<GrantedAuthority> result = new ArrayList<>();
                                for (String role : roles) {
                                    result.add(new GrantedAuthorityImpl(role));
                                }
                                return result.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class DynamicAuthorities implements UserDetails {
                            private final List<GrantedAuthority> unrelated = new ArrayList<>();
                            private final List<String> roles;

                            public DynamicAuthorities(List<String> roles) {
                                this.roles = roles;
                            }

                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                List<GrantedAuthority> result = new ArrayList<>();
                                for (String role : roles) {
                                    result.add(new SimpleGrantedAuthority(role));
                                }
                                return result;
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void convertEmptyGrantedAuthorityArrayInitializerWithoutListImport() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class EmptyInitAuthorities implements UserDetails {
                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return new GrantedAuthority[] {};
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class EmptyInitAuthorities implements UserDetails {
                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                return java.util.List.of();
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void preserveSideEffectingToArrayArgument() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class SideEffectToArrayAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            private GrantedAuthority[] prepareBuffer() {
                                return new GrantedAuthority[0];
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(prepareBuffer());
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class SideEffectToArrayAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            private GrantedAuthority[] prepareBuffer() {
                                return new GrantedAuthority[0];
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(prepareBuffer());
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void doNotTreatShadowedLocalVariableAsAuthorityField() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class ShadowedAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                List<String> authorities = new ArrayList<>();
                                return authorities.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class ShadowedAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                List<String> authorities = new ArrayList<>();
                                return authorities.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void doNotTransformParameterizedGetAuthoritiesOverload() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import org.acegisecurity.GrantedAuthority;

                        public class OverloadedAuthorities {
                            public GrantedAuthority[] getAuthorities(String scope) {
                                return new GrantedAuthority[0];
                            }
                        }
                        """,
                        // language=java
                        """
                        import org.springframework.security.core.GrantedAuthority;

                        public class OverloadedAuthorities {
                            public GrantedAuthority[] getAuthorities(String scope) {
                                return new GrantedAuthority[0];
                            }
                        }
                        """));
    }

    @Test
    void doNotSimplifyToArrayWithSubtypeArrayArgument() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class SubtypeArrayAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(new GrantedAuthorityImpl[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class SubtypeArrayAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(new SimpleGrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void handleSetGrantedAuthorityFieldSafely() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.HashSet;
                        import java.util.Set;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class SetFieldAuthorities implements UserDetails {
                            private final Set<GrantedAuthority> authorities = new HashSet<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.HashSet;
                        import java.util.Set;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class SetFieldAuthorities implements UserDetails {
                            private final Set<GrantedAuthority> authorities = new HashSet<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                return authorities.toArray(new GrantedAuthority[0]);
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void skipMigrationWhenMethodHasMixedConvertibleAndNonConvertibleReturns() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class MixedReturnsAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();
                            private final boolean isAdmin;

                            public MixedReturnsAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            private GrantedAuthority[] prepareBuffer() {
                                return new GrantedAuthority[0];
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                if (isAdmin) {
                                    return new GrantedAuthority[] { new GrantedAuthorityImpl("ROLE_ADMIN") };
                                }
                                return authorities.toArray(prepareBuffer());
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class MixedReturnsAuthorities implements UserDetails {
                            private final List<GrantedAuthority> authorities = new ArrayList<>();
                            private final boolean isAdmin;

                            public MixedReturnsAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            private GrantedAuthority[] prepareBuffer() {
                                return new GrantedAuthority[0];
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                if (isAdmin) {
                                    return new GrantedAuthority[] { new SimpleGrantedAuthority("ROLE_ADMIN") };
                                }
                                return authorities.toArray(prepareBuffer());
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void ignoreReturnsInsideNestedLambdaAndAnonymousClass() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import java.util.function.Supplier;
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class NestedReturnsAuthorities implements UserDetails {
                            private final List<String> roles = new ArrayList<>();

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                List<GrantedAuthority> result = new ArrayList<>();
                                roles.forEach(role -> {
                                    if (role.isEmpty()) {
                                        return;
                                    }
                                    result.add(new GrantedAuthorityImpl(role));
                                });
                                Supplier<String> helper = new Supplier<String>() {
                                    @Override
                                    public String get() {
                                        return "ignored";
                                    }
                                };
                                if (helper.get() != null) {
                                    return result.toArray(new GrantedAuthority[0]);
                                }
                                return new GrantedAuthority[0];
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import java.util.ArrayList;
                        import java.util.List;
                        import java.util.function.Supplier;
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class NestedReturnsAuthorities implements UserDetails {
                            private final List<String> roles = new ArrayList<>();

                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                List<GrantedAuthority> result = new ArrayList<>();
                                roles.forEach(role -> {
                                    if (role.isEmpty()) {
                                        return;
                                    }
                                    result.add(new SimpleGrantedAuthority(role));
                                });
                                Supplier<String> helper = new Supplier<String>() {
                                    @Override
                                    public String get() {
                                        return "ignored";
                                    }
                                };
                                if (helper.get() != null) {
                                    return result;
                                }
                                return List.of();
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """));
    }

    @Test
    void doNotMigrateSubtypeArrayGetAuthoritiesReturnType() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import jenkins.model.Jenkins;
                        import org.acegisecurity.Authentication;
                        import org.acegisecurity.GrantedAuthorityImpl;

                        public class SubtypeReturnTypeAuthorities {
                            public GrantedAuthorityImpl[] getAuthorities() {
                                return new GrantedAuthorityImpl[] { new GrantedAuthorityImpl("ROLE_USER") };
                            }

                            public Authentication current() {
                                return Jenkins.getAuthentication();
                            }
                        }
                        """,
                        // language=java
                        """
                        import jenkins.model.Jenkins;
                        import org.springframework.security.core.Authentication;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;

                        public class SubtypeReturnTypeAuthorities {
                            public SimpleGrantedAuthority[] getAuthorities() {
                                return new SimpleGrantedAuthority[] { new SimpleGrantedAuthority("ROLE_USER") };
                            }

                            public Authentication current() {
                                return Jenkins.getAuthentication2();
                            }
                        }
                        """));
    }

    @Test
    void generatedQualifiedInvocationsUseCanonicalFieldAccessAst() {
        MethodMatcher listOfMatcher = new MethodMatcher("java.util.List of()");
        MethodMatcher arraysAsListMatcher = new MethodMatcher("java.util.Arrays asList(..)");
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import org.acegisecurity.GrantedAuthority;
                        import org.acegisecurity.GrantedAuthorityImpl;
                        import org.acegisecurity.userdetails.UserDetails;

                        public class CanonicalAstAuthorities implements UserDetails {
                            private final boolean isAdmin;

                            public CanonicalAstAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            @Override
                            public GrantedAuthority[] getAuthorities() {
                                if (isAdmin) {
                                    return new GrantedAuthority[] { new GrantedAuthorityImpl("ROLE_ADMIN") };
                                }
                                return new GrantedAuthority[] {};
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        // language=java
                        """
                        import org.springframework.security.core.GrantedAuthority;
                        import org.springframework.security.core.authority.SimpleGrantedAuthority;
                        import org.springframework.security.core.userdetails.UserDetails;
                        import java.util.Collection;

                        public class CanonicalAstAuthorities implements UserDetails {
                            private final boolean isAdmin;

                            public CanonicalAstAuthorities(boolean isAdmin) {
                                this.isAdmin = isAdmin;
                            }

                            @Override
                            public Collection<GrantedAuthority> getAuthorities() {
                                if (isAdmin) {
                                    return java.util.Arrays.asList(new SimpleGrantedAuthority("ROLE_ADMIN"));
                                }
                                return java.util.List.of();
                            }

                            @Override public String getPassword() { return ""; }
                            @Override public String getUsername() { return ""; }
                            @Override public boolean isAccountNonExpired() { return true; }
                            @Override public boolean isAccountNonLocked() { return true; }
                            @Override public boolean isCredentialsNonExpired() { return true; }
                            @Override public boolean isEnabled() { return true; }
                        }
                        """,
                        spec -> spec.afterRecipe(cu -> {
                            J.MethodDeclaration getAuthorities =
                                    cu.getClasses().getFirst().getBody().getStatements().stream()
                                            .filter(J.MethodDeclaration.class::isInstance)
                                            .map(J.MethodDeclaration.class::cast)
                                            .filter(md -> "getAuthorities".equals(md.getSimpleName()))
                                            .findFirst()
                                            .orElseThrow();
                            J.If ifStmt = (J.If)
                                    getAuthorities.getBody().getStatements().get(0);
                            J.Return adminReturn = (J.Return) ((J.Block) ifStmt.getThenPart())
                                    .getStatements()
                                    .getFirst();
                            J.MethodInvocation asListCall =
                                    assertInstanceOf(J.MethodInvocation.class, adminReturn.getExpression());
                            assertInstanceOf(J.FieldAccess.class, asListCall.getSelect());
                            assertTrue(arraysAsListMatcher.matches(asListCall));

                            J.Return emptyReturn = (J.Return)
                                    getAuthorities.getBody().getStatements().get(1);
                            J.MethodInvocation listOfCall =
                                    assertInstanceOf(J.MethodInvocation.class, emptyReturn.getExpression());
                            assertInstanceOf(J.FieldAccess.class, listOfCall.getSelect());
                            assertTrue(listOfMatcher.matches(listOfCall));
                        })));
    }

    @Test
    void keepAcegiAclSidTypesUnchanged() {
        rewriteRun(
                spec -> {
                    var parser = JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true);
                    collectRewriteTestDependencies().forEach(parser::addClasspathEntry);
                    spec.recipe(new MigrateAcegiSecurityToSpringSecurity()).parser(parser);
                },
                java(
                        // language=java
                        """
                        import hudson.security.Permission;
                        import hudson.security.SidACL;
                        import org.acegisecurity.Authentication;
                        import org.acegisecurity.acls.sid.Sid;
                        import jenkins.model.Jenkins;

                        public class Foo {
                            public Authentication current() {
                                return Jenkins.getAuthentication();
                            }

                            private static final class AlwaysAllowACL extends SidACL {
                                @Override
                                protected Boolean hasPermission(Sid p, Permission permission) {
                                    return true;
                                }
                            }
                        }
                        """,
                        // language=java
                        """
                        import hudson.security.Permission;
                        import hudson.security.SidACL;
                        import org.springframework.security.core.Authentication;
                        import org.acegisecurity.acls.sid.Sid;
                        import jenkins.model.Jenkins;

                        public class Foo {
                            public Authentication current() {
                                return Jenkins.getAuthentication2();
                            }

                            private static final class AlwaysAllowACL extends SidACL {
                                @Override
                                protected Boolean hasPermission(Sid p, Permission permission) {
                                    return true;
                                }
                            }
                        }
                        """));
    }
}
