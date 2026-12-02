package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * CAP.21 e CAP.22 (spec P, P4, D16): a equipe da clínica. O responsável convida (perfis Recepção e Gestão), muda o perfil, desativa e gera senha nova; a senha temporária aparece uma
 * vez e nunca vai para log nem para auditoria; nenhum usuário do cliente concede função técnica (D5) nem perfil acima do que ele mesmo tem; ninguém se desativa nem rebaixa o último
 * responsável; o limite de usuários vale; usuário de A nunca vê nem altera usuário de B (404); desativar derruba a sessão. Sem rede, dados sintéticos.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class EquipeDaClinicaTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/usuarios";
	private static final AtomicInteger IPS = new AtomicInteger(10);
	private static final long RESPONSAVEL_DE_C = 390;
	private static final Map<String, String> RECEPCAO = Map.of("atendimento_indicadores", "ver", "atendimento_conversas", "editar", "atendimento_envio",
			"editar",
			"atendimento_fila", "ver", "atendimento_bloqueios", "ver", "agenda", "editar");
	private static final Map<String, String> GESTAO = Map.of("atendimento_indicadores", "ver", "atendimento_conversas", "editar", "atendimento_envio", "editar",
			"atendimento_fila", "ver", "atendimento_bloqueios", "editar", "cliente_config", "editar", "numeros", "editar", "agenda", "editar");

	private String responsavelDeB;

	/** O responsável sintético de uma clínica: o que o cliente usa, mais configurar a IA e a equipe. */
	private static Map<String, String> gradeDoResponsavel() {
		var grade = new LinkedHashMap<>(funcoesDoCliente());
		grade.put("cliente_config", "editar");
		grade.put("cliente_equipe", "editar");
		return grade;
	}

	@BeforeEach
	void semear() {
		responsavelDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", gradeDoResponsavel());
		criarCliente(3, "Clinica Sintetica C", "ativo");
		usuarioDoCliente(3, RESPONSAVEL_DE_C, "cris.c", gradeDoResponsavel());
		usuarioDoCliente(1, USUARIO_DE_A, "ana.a", gradeDoResponsavel());
	}

	private MvcResult convidar(String token, String nome, String email, String perfil) {
		return pedirFora("POST", ROTA, token, "{\"nome\":\"" + nome + "\",\"email\":\"" + email + "\",\"perfil\":\"" + perfil + "\"}");
	}

	private long convidarOk(String token, String nome, String email, String perfil) {
		var r = convidar(token, nome, email, perfil);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return idDoLogin(email);
	}

	private static long idDoLogin(String login) {
		return Long.parseLong(comoSuperusuario("SELECT id FROM painel_usuario WHERE login = '" + login + "'"));
	}

	/** A pessoa abre o link do convite que acabou de sair e escolhe a senha (spec E): devolve a resposta do aceite (a sessão). */
	private MvcResult aceitarOUltimoConvite(String senha) {
		return pedirFora("POST", "/api/conta/convite/aceitar", null, "{\"token\":\"" + carteiro.tokenDoUltimo() + "\",\"senha\":\"" + senha + "\"}");
	}

	private MvcResult mudar(String token, long id, String corpo) {
		return pedirFora("PUT", ROTA + "/" + id, token, corpo);
	}

	private MvcResult senhaNova(String token, long id) {
		return pedirFora("POST", ROTA + "/" + id + "/senha", token, null);
	}

	private static String gradeGravada(long usuario) {
		return comoSuperusuario(
				"SELECT coalesce(string_agg(funcao || ':' || nivel, ',' ORDER BY funcao), '') FROM painel_permissao WHERE usuario_id = " + usuario);
	}

	private static String gradeEsperada(Map<String, String> funcoes) {
		var itens = new ArrayList<String>();
		new TreeMap<>(funcoes).forEach((f, n) -> itens.add(f + ":" + n));
		return String.join(",", itens);
	}

	private static String fotografiaDeUsuarios(String filtro) {
		return comoSuperusuario(
				"SELECT string_agg(id || ':' || ativo || ':' || nome || ':' || versao_sessao || ':' || senha_hash, '|' ORDER BY id) FROM painel_usuario WHERE "
						+ filtro);
	}

	private MvcResult entrar(String login, String senha) {
		String corpo = "{\"usuario\":\"" + login + "\",\"senha\":\"" + senha + "\"}";
		String ip = "203.0.113." + IPS.getAndIncrement();
		return ForaDoContexto.chamar(() -> mvc.perform(MockMvcRequestBuilders.request(HttpMethod.POST, "/api/auth/login").contentType("application/json")
				.content(corpo.getBytes(StandardCharsets.UTF_8)).with(r -> {
					r.setRemoteAddr(ip);
					return r;
				})).andReturn());
	}

	private static List<String> menuDe(MvcResult painel) {
		var menu = new ArrayList<String>();
		corpo(painel).get("menu").forEach(n -> menu.add(n.asString()));
		return menu;
	}

	// --- CAP.21: convidar ---

	@Test
	void cap21_o_convite_de_recepcao_cria_o_usuario_com_exatamente_as_funcoes_do_perfil_e_troca_de_senha_obrigatoria() {
		var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(r)).isEqualTo(201);
		var nomes = new ArrayList<String>();
		corpo(r).propertyNames().forEach(nomes::add);
		assertThat(nomes).containsExactly("email", "enviado");
		assertThat(corpo(r).get("email").asString()).isEqualTo("rita@clinica-b.example.com");
		long id = idDoLogin("rita@clinica-b.example.com");
		assertThat(gradeGravada(id)).isEqualTo(gradeEsperada(RECEPCAO));
		assertThat(comoSuperusuario("SELECT tenant_id || ':' || ativo || ':' || trocar_senha FROM painel_usuario WHERE id = " + id)).isEqualTo("2:true:true");
	}

	@Test
	void cap21_o_convite_de_gestao_da_as_funcoes_da_gestao_e_nunca_uma_funcao_tecnica() {
		long id = convidarOk(responsavelDeB, "Gil Gestao", "gil@clinica-b.example.com", "gestao");
		assertThat(gradeGravada(id)).isEqualTo(gradeEsperada(GESTAO));
		for (String funcao : List.of("conversas", "atendimento_config", "atendimento_sombra", "atendimento_envio_massa", "atendimento_integracao",
				"atendimento_assistente", "logs",
				"cliente_equipe", "atendimento_exclusao")) {
			assertThat(comoSuperusuario("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + id + " AND funcao = '" + funcao + "'")).as(funcao)
					.isEqualTo("0");
		}
	}

	@Test
	void cap21_o_convite_nao_leva_senha_e_a_senha_nova_de_quem_ja_entrou_aparece_so_na_resposta_e_nunca_vai_para_banco_log_nem_auditoria(CapturedOutput saida) {
		var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(texto(r)).doesNotContain("senha");
		long id = idDoLogin("rita@clinica-b.example.com");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE id = " + id + " AND senha_hash NOT LIKE 'scrypt$%'")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE rota = '/api/cliente/usuarios' AND metodo = 'POST' AND status = 201"))
				.isEqualTo("1");
		// a lista nunca devolve a senha nem o hash
		assertThat(texto(obterFora(ROTA, responsavelDeB))).doesNotContain("senha").doesNotContain("scrypt");
		// quem ainda não abriu o convite não recebe senha nova; depois de entrar, a senha nova aparece só na resposta
		assertThat(status(senhaNova(responsavelDeB, id))).isEqualTo(409);
		assertThat(status(aceitarOUltimoConvite("a-senha-que-a-rita-escolheu-1"))).isEqualTo(200);
		String novaSenha = corpo(senhaNova(responsavelDeB, id)).get("senha_temporaria").asString();
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE row_to_json(painel_auditoria)::text LIKE '%" + novaSenha + "%'"))
				.isEqualTo("0");
		assertThat(saida.getAll()).doesNotContain(novaSenha).doesNotContain("a-senha-que-a-rita-escolheu-1");
	}

	@Test
	void cap21_o_convidado_entra_pelo_link_e_ve_so_o_que_a_recepcao_ve() {
		convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		var aceito = aceitarOUltimoConvite("a-senha-que-a-rita-escolheu-1");
		assertThat(status(aceito)).as(texto(aceito)).isEqualTo(200);
		String token = corpo(aceito).get("token").asString();
		var painel = painelComo(token);
		assertThat(corpo(painel).get("modo").asString()).isEqualTo("cliente");
		assertThat(corpo(painel).get("responsavel").asBoolean()).isFalse();
		assertThat(menuDe(painel)).containsExactly("inicio", "indicadores", "conversas", "esperando", "conta");
		// a troca de senha já foi a do link; a recepção não alcança a equipe
		var livre = obterFora(ROTA, token);
		assertThat(status(livre)).isEqualTo(403);
		assertThat(corpo(livre).get("detail").asString()).isEqualTo("cliente_equipe");
		// e a mesma senha entra pela tela de login
		assertThat(status(entrar("rita@clinica-b.example.com", "a-senha-que-a-rita-escolheu-1"))).isEqualTo(200);
	}

	@Test
	void cap21_o_responsavel_ve_equipe_no_menu_e_o_perfil_gestao_nao() {
		assertThat(menuDe(painelComo(responsavelDeB))).contains("equipe");
		long gestao = convidarOk(responsavelDeB, "Gil Gestao", "gil@clinica-b.example.com", "gestao");
		assertThat(menuDe(painelComo(tokenDoUsuario(gestao)))).contains("configurar", "whatsapp").doesNotContain("equipe");
	}

	@Test
	void cap21_a_lista_traz_so_os_campos_da_spec_e_o_perfil_de_cada_um() {
		convidarOk(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		convidarOk(responsavelDeB, "Gil Gestao", "gil@clinica-b.example.com", "gestao");
		usuarioDoCliente(2, 295, "paulo.b", Map.of("atendimento_conversas", "ver"));
		var r = obterFora(ROTA, responsavelDeB);
		assertThat(status(r)).isEqualTo(200);
		var nomes = new ArrayList<String>();
		corpo(r).get(0).propertyNames().forEach(nomes::add);
		assertThat(nomes).containsExactly("id", "nome", "login", "perfil", "ativo", "ultimo_login_em", "convite_pendente", "convite_expira_em",
				"pode_desativar");
		var perfis = new LinkedHashMap<String, String>();
		corpo(r).forEach(u -> perfis.put(u.get("login").asString(), u.get("perfil").asString()));
		assertThat(perfis).containsEntry("bia.b", "responsavel").containsEntry("rita@clinica-b.example.com", "recepcao")
				.containsEntry("gil@clinica-b.example.com", "gestao").containsEntry("paulo.b", "personalizado").hasSize(4);
	}

	@Test
	void cau5_21c_pode_desativar_e_falso_para_o_unico_responsavel_e_para_quem_ja_esta_desativado() {
		convidarOk(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		var unico = porLogin(obterFora(ROTA, responsavelDeB));
		assertThat(unico.get("bia.b").get("pode_desativar").asBoolean()).as("único responsável").isFalse();
		assertThat(unico.get("rita@clinica-b.example.com").get("pode_desativar").asBoolean()).as("recepção ativa").isTrue();

		// com um segundo responsável, os dois podem sair (o servidor ainda trava o último na hora)
		usuarioDoCliente(2, 291, "bia2.b", gradeDoResponsavel());
		var dois = porLogin(obterFora(ROTA, responsavelDeB));
		assertThat(dois.get("bia.b").get("pode_desativar").asBoolean()).isTrue();
		assertThat(dois.get("bia2.b").get("pode_desativar").asBoolean()).isTrue();

		// desativada: não há o que desativar; e quem sobra volta a ser o único
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajudar a clinica a mexer na equipe"));
		assertThat(status(mudar(acesso, 291, "{\"ativo\":false}"))).isEqualTo(200);
		var depois = porLogin(obterFora(ROTA, responsavelDeB));
		assertThat(depois.get("bia2.b").get("pode_desativar").asBoolean()).as("desativada").isFalse();
		assertThat(depois.get("bia.b").get("pode_desativar").asBoolean()).as("voltou a ser a única").isFalse();
		assertThat(status(mudar(acesso, USUARIO_DE_B, "{\"ativo\":false}"))).as("o servidor segue recusando").isEqualTo(409);
	}

	private Map<String, tools.jackson.databind.JsonNode> porLogin(org.springframework.test.web.servlet.MvcResult r) {
		var mapa = new LinkedHashMap<String, tools.jackson.databind.JsonNode>();
		corpo(r).forEach(u -> mapa.put(u.get("login").asString(), u));
		return mapa;
	}

	@Test
	void cap21_o_limite_de_usuarios_ativos_e_3_por_padrao_e_o_409_vem_com_o_codigo() {
		convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		var r = convidar(responsavelDeB, "Zeca", "zeca@clinica-b.example.com", "recepcao");
		assertThat(status(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("limite_de_usuarios");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2")).isEqualTo("3");
	}

	@Test
	void cap21_a_coluna_usuarios_do_cliente_manda_no_limite_e_desativar_libera_a_vaga() {
		comoSuperusuarioExecutar("INSERT INTO limite_do_cliente (tenant_id, usuarios) VALUES (2, 4) ON CONFLICT (tenant_id) DO UPDATE SET usuarios = 4");
		long rita = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		convidarOk(responsavelDeB, "Zeca", "zeca@clinica-b.example.com", "recepcao");
		assertThat(status(convidar(responsavelDeB, "Ana", "ana@clinica-b.example.com", "recepcao"))).isEqualTo(409);
		// desativar a Rita libera uma vaga; reativá-la com o limite cheio dá 409
		assertThat(status(mudar(responsavelDeB, rita, "{\"ativo\":false}"))).isEqualTo(200);
		convidarOk(responsavelDeB, "Ana", "ana@clinica-b.example.com", "recepcao");
		var reativar = mudar(responsavelDeB, rita, "{\"ativo\":true}");
		assertThat(status(reativar)).isEqualTo(409);
		assertThat(corpo(reativar).get("detail").asString()).isEqualTo("limite_de_usuarios");
		assertThat(comoSuperusuario("SELECT ativo FROM painel_usuario WHERE id = " + rita)).isEqualTo("f");
	}

	@Test
	void cap21_o_limite_de_um_cliente_nao_vale_para_o_outro() {
		comoSuperusuarioExecutar("INSERT INTO limite_do_cliente (tenant_id, usuarios) VALUES (3, 10) ON CONFLICT (tenant_id) DO UPDATE SET usuarios = 10");
		convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		assertThat(status(convidar(responsavelDeB, "Zeca", "zeca@clinica-b.example.com", "recepcao"))).isEqualTo(409);
		String deC = tokenDoUsuario(RESPONSAVEL_DE_C);
		for (int i = 0; i < 5; i++) {
			convidarOk(deC, "Pessoa " + i, "pessoa" + i + "@clinica-c.example.com", "recepcao");
		}
	}

	@Test
	void cap21_login_repetido_na_propria_equipe_da_409_e_em_outro_cliente_ou_na_equipe_da_operacao_da_409_email_ja_tem_conta_sem_criar_nada() {
		comoSuperusuarioExecutar("UPDATE painel_usuario SET login = 'ana@clinica-a.example.com' WHERE id = " + USUARIO_DE_A,
				"UPDATE painel_usuario SET login = 'cris@clinica-c.example.com' WHERE id = " + RESPONSAVEL_DE_C);
		convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		criarMembro("membro.equipe@deuretorno.example.com");
		String antes = comoSuperusuario("SELECT count(*) FROM painel_usuario");
		for (String email : new String[]{"rita@clinica-b.example.com", "RITA@Clinica-B.example.com", "  rita@clinica-b.example.com  "}) {
			var r = convidar(responsavelDeB, "Outra", email, "recepcao");
			assertThat(status(r)).as(email).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("Já existe um usuário com esse login");
		}
		// outro cliente e equipe da operação: 409 honesto, sem criar nem enviar (spec E, D6)
		carteiro.zerar();
		for (String email : new String[]{"ana@clinica-a.example.com", "cris@clinica-c.example.com", "membro.equipe@deuretorno.example.com"}) {
			var r = convidar(responsavelDeB, "Outra", email, "recepcao");
			assertThat(status(r)).as(email).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("email_ja_tem_conta");
		}
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario")).isEqualTo(antes);
	}

	@Test
	void cap21_o_convite_valida_os_campos_e_nao_aceita_funcao_nem_perfil_que_nao_se_concede() {
		for (String corpo : new String[]{"{}", "{\"nome\":\"X\",\"email\":\"x@clinica-b.example.com\"}",
				"{\"nome\":\"\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"recepcao\"}",
				"{\"nome\":\"X\",\"email\":\"sem-arroba\",\"perfil\":\"recepcao\"}",
				"{\"nome\":\"X\",\"email\":\"x+tag@clinica-b.example.com\",\"perfil\":\"recepcao\"}",
				"{\"nome\":\"X\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"responsavel\"}",
				"{\"nome\":\"X\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"personalizado\"}",
				"{\"nome\":\"X\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"gestao\",\"permissoes\":{\"logs\":\"editar\"}}",
				"{\"nome\":\"X\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"gestao\",\"funcoes\":[\"atendimento_config\"]}",
				"{\"nome\":\"X\\u202eY\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"recepcao\"}",
				"{\"nome\":\"" + "n".repeat(81) + "\",\"email\":\"x@clinica-b.example.com\",\"perfil\":\"recepcao\"}",
				"{\"nome\":7,\"email\":\"x@clinica-b.example.com\",\"perfil\":\"recepcao\"}", "[]", "isto nao e json"}) {
			assertThat(status(pedirFora("POST", ROTA, responsavelDeB, corpo))).as(corpo).isEqualTo(422);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2")).isEqualTo("1");
	}

	// --- CAP.22: quem pode, e o que ninguém pode ---

	@Test
	void cap22_quem_nao_e_o_responsavel_recebe_403_em_todas_as_rotas_da_equipe() {
		long recepcao = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		long gestao = convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		// o convite deixa a troca de senha pendente; aqui a troca já foi feita, para o 403 ser o da função
		comoSuperusuarioExecutar("UPDATE painel_usuario SET trocar_senha = false WHERE tenant_id = 2");
		for (long quem : new long[]{recepcao, gestao}) {
			String token = tokenDoUsuario(quem);
			assertThat(status(obterFora(ROTA, token))).isEqualTo(403);
			var post = convidar(token, "Y", "y@clinica-b.example.com", "recepcao");
			assertThat(status(post)).isEqualTo(403);
			assertThat(corpo(post).get("detail").asString()).isEqualTo("cliente_equipe");
			assertThat(status(mudar(token, recepcao, "{\"ativo\":false}"))).isEqualTo(403);
			assertThat(status(senhaNova(token, recepcao))).isEqualTo(403);
		}
		assertThat(comoSuperusuario("SELECT ativo FROM painel_usuario WHERE id = " + recepcao)).isEqualTo("t");
	}

	@Test
	void cap22_com_cliente_equipe_so_ver_le_a_lista_mas_nao_escreve() {
		String leitor = usuarioDoCliente(2, 296, "leitor.b", Map.of("cliente_equipe", "ver"));
		assertThat(status(obterFora(ROTA, leitor))).isEqualTo(200);
		assertThat(status(convidar(leitor, "Y", "y@clinica-b.example.com", "recepcao"))).isEqualTo(403);
		assertThat(status(mudar(leitor, USUARIO_DE_B, "{\"nome\":\"Outro\"}"))).isEqualTo(403);
		assertThat(status(senhaNova(leitor, USUARIO_DE_B))).isEqualTo(403);
	}

	@Test
	void cap22_ninguem_concede_perfil_acima_do_que_ele_mesmo_tem() {
		comoSuperusuarioExecutar("INSERT INTO limite_do_cliente (tenant_id, usuarios) VALUES (2, 10) ON CONFLICT (tenant_id) DO UPDATE SET usuarios = 10");
		// uma pessoa com a equipe, mas sem configurar a IA nem os números: não concede a gestão
		String gerente = usuarioDoCliente(2, 297, "gerente.b",
				Map.of("cliente_equipe", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar",
						"atendimento_envio", "editar", "atendimento_fila", "ver", "atendimento_bloqueios", "ver", "agenda", "editar"));
		var acima = convidar(gerente, "Gil", "gil@clinica-b.example.com", "gestao");
		assertThat(status(acima)).isEqualTo(403);
		assertThat(corpo(acima).get("detail").asString()).isEqualTo("perfil_acima_do_seu");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE login = 'gil@clinica-b.example.com'")).isEqualTo("0");
		// o que cabe no que ele tem, concede
		long rita = convidarOk(gerente, "Rita", "rita@clinica-b.example.com", "recepcao");
		// e não sobe alguém para a gestão nem mexe em quem tem mais do que ele
		long gestao = convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		assertThat(status(mudar(gerente, gestao, "{\"ativo\":false}"))).isEqualTo(403);
		assertThat(status(senhaNova(gerente, gestao))).isEqualTo(403);
		assertThat(status(mudar(gerente, USUARIO_DE_B, "{\"nome\":\"Tomei a conta\"}"))).isEqualTo(403);
		assertThat(status(mudar(gerente, rita, "{\"perfil\":\"gestao\"}"))).isEqualTo(403);
		assertThat(gradeGravada(rita)).isEqualTo(gradeEsperada(RECEPCAO));
		assertThat(comoSuperusuario("SELECT nome FROM painel_usuario WHERE id = " + USUARIO_DE_B)).isEqualTo("bia.b");
	}

	@Test
	void cap22_a_barreira_tecnica_nenhuma_rota_da_equipe_grava_funcao_tecnica() {
		long id = convidarOk(responsavelDeB, "Gil", "gil@clinica-b.example.com", "gestao");
		for (String corpo : new String[]{"{\"permissoes\":{\"atendimento_config\":\"editar\"}}", "{\"funcao\":\"logs\"}", "{\"perfil\":\"tecnico\"}"}) {
			assertThat(status(mudar(responsavelDeB, id, corpo))).as(corpo).isEqualTo(422);
		}
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM painel_permissao WHERE tenant_id = 2 AND funcao IN ('conversas', 'atendimento_config', 'atendimento_sombra', "
						+ "'atendimento_envio_massa', 'atendimento_integracao', 'atendimento_assistente', 'logs')"))
				.isEqualTo("0");
	}

	@Test
	void cap22_o_responsavel_muda_nome_e_perfil_e_a_grade_e_trocada_inteira() {
		long id = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		var r = mudar(responsavelDeB, id, "{\"nome\":\"  Rita Souza  \",\"perfil\":\"gestao\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Rita Souza");
		assertThat(corpo(r).get("perfil").asString()).isEqualTo("gestao");
		assertThat(gradeGravada(id)).isEqualTo(gradeEsperada(GESTAO));
		assertThat(status(mudar(responsavelDeB, id, "{\"perfil\":\"recepcao\"}"))).isEqualTo(200);
		assertThat(gradeGravada(id)).isEqualTo(gradeEsperada(RECEPCAO));
		// só os campos enviados mudam, e o login nunca muda
		assertThat(status(mudar(responsavelDeB, id, "{\"login\":\"outro@x.example.com\"}"))).isEqualTo(422);
		assertThat(comoSuperusuario("SELECT login || '|' || nome FROM painel_usuario WHERE id = " + id)).isEqualTo("rita@clinica-b.example.com|Rita Souza");
	}

	@Test
	void cap22_desativar_derruba_a_sessao_aberta_e_o_login_dela() {
		long id = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		String senha = "a-senha-que-a-rita-escolheu-1";
		assertThat(status(aceitarOUltimoConvite(senha))).isEqualTo(200);
		String token = tokenDoUsuario(id, 2);
		assertThat(status(painelComo(token))).isEqualTo(200);
		assertThat(status(mudar(responsavelDeB, id, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(status(painelComo(token))).as("a sessão aberta caiu").isEqualTo(401);
		assertThat(comoSuperusuario("SELECT versao_sessao FROM painel_usuario WHERE id = " + id)).isEqualTo("3");
		assertThat(status(entrar("rita@clinica-b.example.com", senha))).as("desativada, não entra").isBetween(401, 403);
		// o histórico fica: não há DELETE e a linha segue lá
		assertThat(status(pedirFora("DELETE", ROTA + "/" + id, responsavelDeB, null))).isIn(404, 405);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE id = " + id)).isEqualTo("1");
		// reativar (com vaga) devolve o acesso
		assertThat(status(mudar(responsavelDeB, id, "{\"ativo\":true}"))).isEqualTo(200);
		assertThat(status(entrar("rita@clinica-b.example.com", senha))).isEqualTo(200);
	}

	@Test
	void cap22_a_senha_nova_obriga_a_troca_e_a_antiga_deixa_de_valer() {
		long id = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		String antiga = "a-senha-que-a-rita-escolheu-1";
		assertThat(status(aceitarOUltimoConvite(antiga))).isEqualTo(200);
		var nova = senhaNova(responsavelDeB, id);
		assertThat(status(nova)).isEqualTo(200);
		assertThat(nova.getResponse().getHeader("Cache-Control")).contains("no-store");
		String novaSenha = corpo(nova).get("senha_temporaria").asString();
		assertThat(novaSenha).isNotEqualTo(antiga);
		assertThat(status(entrar("rita@clinica-b.example.com", antiga))).isEqualTo(401);
		assertThat(status(entrar("rita@clinica-b.example.com", novaSenha))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT trocar_senha FROM painel_usuario WHERE id = " + id)).isEqualTo("t");
		assertThat(comoSuperusuario("SELECT versao_sessao FROM painel_usuario WHERE id = " + id)).isEqualTo("3");
	}

	@Test
	void cap22_o_responsavel_nao_se_desativa_nao_se_rebaixa_e_nao_gera_a_propria_senha_mas_muda_o_nome() {
		// com um segundo responsável ativo, o "último" não é o motivo: é a regra de si mesmo
		usuarioDoCliente(2, 291, "bia2.b", gradeDoResponsavel());
		for (String corpo : new String[]{"{\"ativo\":false}", "{\"perfil\":\"gestao\"}", "{\"perfil\":\"recepcao\",\"nome\":\"Bia\"}"}) {
			var r = mudar(responsavelDeB, USUARIO_DE_B, corpo);
			assertThat(status(r)).as(corpo).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("proprio_responsavel");
		}
		assertThat(status(senhaNova(responsavelDeB, USUARIO_DE_B))).isEqualTo(409);
		assertThat(comoSuperusuario("SELECT ativo || ':' || versao_sessao || ':' || nome FROM painel_usuario WHERE id = " + USUARIO_DE_B))
				.isEqualTo("true:1:bia.b");
		assertThat(gradeGravada(USUARIO_DE_B)).isEqualTo(gradeEsperada(gradeDoResponsavel()));
		var nome = mudar(responsavelDeB, USUARIO_DE_B, "{\"nome\":\"Bia Responsavel\",\"perfil\":\"responsavel\",\"ativo\":true}");
		assertThat(status(nome)).as(texto(nome)).isEqualTo(200);
		assertThat(corpo(nome).get("nome").asString()).isEqualTo("Bia Responsavel");
	}

	@Test
	void cap22_ninguem_desativa_nem_rebaixa_o_ultimo_responsavel_nem_a_equipe_em_acesso_editar() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajudar a clinica a mexer na equipe"));
		for (String corpo : new String[]{"{\"ativo\":false}", "{\"perfil\":\"gestao\"}", "{\"perfil\":\"recepcao\"}"}) {
			var r = mudar(acesso, USUARIO_DE_B, corpo);
			assertThat(status(r)).as(corpo).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("ultimo_responsavel");
		}
		assertThat(comoSuperusuario("SELECT ativo FROM painel_usuario WHERE id = " + USUARIO_DE_B)).isEqualTo("t");
		// com um segundo responsável, um deles pode sair, o outro vira o último
		usuarioDoCliente(2, 291, "bia2.b", gradeDoResponsavel());
		assertThat(status(mudar(acesso, USUARIO_DE_B, "{\"ativo\":false}"))).isEqualTo(200);
		var ultimo = mudar(acesso, 291, "{\"ativo\":false}");
		assertThat(status(ultimo)).isEqualTo(409);
		assertThat(corpo(ultimo).get("detail").asString()).isEqualTo("ultimo_responsavel");
	}

	@Test
	void cap22_um_responsavel_desativado_nao_conta_como_responsavel_ativo() {
		usuarioDoCliente(2, 291, "bia2.b", gradeDoResponsavel());
		comoSuperusuarioExecutar("UPDATE painel_usuario SET ativo = false WHERE id = 291");
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajudar a clinica a mexer na equipe"));
		assertThat(status(mudar(acesso, USUARIO_DE_B, "{\"ativo\":false}"))).isEqualTo(409);
	}

	@Test
	void cap22_usuario_de_a_e_de_c_da_404_para_b_igual_ao_de_um_id_que_nao_existe_e_nada_muda() {
		convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		String antes = fotografiaDeUsuarios("tenant_id <> 2");
		String permissoesAntes = comoSuperusuario(
				"SELECT string_agg(usuario_id || funcao || nivel, '|' ORDER BY usuario_id, funcao) FROM painel_permissao WHERE tenant_id <> 2");
		long inexistente = 999_999;
		for (long id : new long[]{USUARIO_DE_A, RESPONSAVEL_DE_C}) {
			for (String corpo : new String[]{"{\"ativo\":false}", "{\"perfil\":\"recepcao\"}", "{\"nome\":\"Invadido\"}"}) {
				var r = mudar(responsavelDeB, id, corpo);
				var vazio = mudar(responsavelDeB, inexistente, corpo);
				assertThat(status(r)).as(id + " " + corpo).isEqualTo(404);
				assertThat(texto(r).replace(String.valueOf(id), "{ID}")).isEqualTo(texto(vazio).replace(String.valueOf(inexistente), "{ID}"));
			}
			var senha = senhaNova(responsavelDeB, id);
			assertThat(status(senha)).isEqualTo(404);
			assertThat(texto(senha)).doesNotContain("senha_temporaria");
		}
		assertThat(fotografiaDeUsuarios("tenant_id <> 2")).isEqualTo(antes);
		assertThat(comoSuperusuario(
				"SELECT string_agg(usuario_id || funcao || nivel, '|' ORDER BY usuario_id, funcao) FROM painel_permissao WHERE tenant_id <> 2"))
				.isEqualTo(permissoesAntes);
		// a lista de B só tem os de B
		var logins = new ArrayList<String>();
		corpo(obterFora(ROTA, responsavelDeB)).forEach(u -> logins.add(u.get("login").asString()));
		assertThat(logins).containsExactlyInAnyOrder("bia.b", "rita@clinica-b.example.com");
	}

	@Test
	void cap22_o_convite_de_b_nunca_cria_usuario_nem_permissao_em_a_ou_c() {
		long id = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id <> 2 AND login = 'rita@clinica-b.example.com'")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_usuario WHERE id = " + id)).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT count(DISTINCT tenant_id) FROM painel_permissao WHERE usuario_id = " + id)).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_permissao WHERE usuario_id = " + id + " LIMIT 1")).isEqualTo("2");
	}

	@Test
	void cap22_id_malformado_da_4xx_e_nunca_500() {
		for (String id : new String[]{"abc", "0", "-1", "99999999999999999999", "1e3"}) {
			assertThat(status(pedirFora("PUT", ROTA + "/" + id, responsavelDeB, "{}"))).as(id).isBetween(400, 499);
			assertThat(status(pedirFora("POST", ROTA + "/" + id + "/senha", responsavelDeB, null))).as(id).isBetween(400, 499);
		}
	}

	// --- a rota só existe para o cliente, com a chave ligada ---

	@Test
	void d3_a_instalacao_recebe_404_nas_quatro_rotas_mesmo_com_cliente_equipe() {
		String deA = tokenDoUsuario(USUARIO_DE_A);
		assertThat(status(obterFora(ROTA, deA))).isEqualTo(404);
		assertThat(status(convidar(deA, "Rita", "rita@clinica-a.example.com", "recepcao"))).isEqualTo(404);
		assertThat(status(mudar(deA, USUARIO_DE_A, "{\"nome\":\"x\"}"))).isEqualTo(404);
		assertThat(status(senhaNova(deA, USUARIO_DE_A))).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 1")).isEqualTo("1");
	}

	@Test
	void d16_o_cliente_pendente_recebe_403_cliente_pendente() {
		criarCliente(4, "Clinica Pendente", "pendente");
		String pendente = usuarioDoCliente(4, 490, "pedro.d", gradeDoResponsavel());
		var post = convidar(pendente, "Rita", "rita@clinica-d.example.com", "recepcao");
		assertThat(status(post)).isEqualTo(403);
		assertThat(corpo(post).get("detail").asString()).isEqualTo("cliente_pendente");
		assertThat(status(mudar(pendente, 490, "{\"nome\":\"x\"}"))).isEqualTo(403);
		assertThat(status(obterFora(ROTA, pendente))).isEqualTo(403);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 4")).isEqualTo("1");
	}

	@Test
	void d16_a_equipe_em_acesso_ver_so_le_e_em_editar_mexe_na_equipe_do_cliente_mas_nao_convida_e_a_auditoria_leva_o_login_dela() {
		long rita = convidarOk(responsavelDeB, "Rita", "rita@clinica-b.example.com", "recepcao");
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora(ROTA, ver))).isEqualTo(200);
		var recusado = convidar(ver, "Gil", "gil@clinica-b.example.com", "gestao");
		assertThat(status(recusado)).isEqualTo(403);
		assertThat(corpo(recusado).get("detail").asString()).isEqualTo("somente_leitura");
		String editar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajustar a equipe a pedido da clinica"));
		// o e-mail e a cota rodam na camada da equipe: o convite é do responsável da clínica (spec E)
		var convite = convidar(editar, "Gil", "gil@clinica-b.example.com", "gestao");
		assertThat(status(convite)).isEqualTo(403);
		assertThat(corpo(convite).get("detail").asString()).isEqualTo("convite_so_do_responsavel");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE login = 'gil@clinica-b.example.com'")).isEqualTo("0");
		assertThat(status(mudar(editar, rita, "{\"nome\":\"Rita Souza\"}"))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_usuario WHERE id = " + rita)).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT login FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'PUT' AND rota = '/api/cliente/usuarios/{id}'"))
				.isEqualTo("equipe:dono");
	}

	@Test
	void d16_sem_token_401() {
		assertThat(status(obterFora(ROTA, null))).isEqualTo(401);
		assertThat(status(pedirFora("POST", ROTA, null, "{}"))).isEqualTo(401);
	}
}
