package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec E (CAE.1 a CAE.10): o convite da Equipe por e-mail. O responsável convida e a pessoa recebe um link de uso único (72 h) para escolher a própria senha e entrar; reenviar invalida o
 * link anterior, cancelar apaga a pessoa que nunca entrou, e-mail fora do ar não cria nada, conta existente responde igual, o isolamento entre clientes vale e nenhum token ou senha vai
 * para log, auditoria ou banco. Carteiro falso, relógio fixo, dados sintéticos, nada de rede.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ConviteDaEquipeTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/usuarios";
	private static final String ACEITAR = "/api/conta/convite/aceitar";
	private static final String SENHA = "uma-senha-bem-forte-123";
	private static final AtomicInteger IPS = new AtomicInteger(10);
	private static final long USUARIO_DE_C = 390;
	private static final long RECEPCAO_DE_B = 291;
	private static final Map<String, String> RECEPCAO = Map.of("atendimento_indicadores", "ver", "atendimento_conversas", "editar", "atendimento_envio",
			"editar",
			"atendimento_fila", "ver", "atendimento_bloqueios", "ver", "agenda", "editar");

	@Autowired
	private java.util.List<ParteDoExpurgo> partes;

	private String responsavelDeB;
	private String responsavelDeC;

	@BeforeEach
	void semear() {
		var grade = new LinkedHashMap<>(funcoesDoCliente());
		grade.put("cliente_config", "editar");
		grade.put("cliente_equipe", "editar");
		responsavelDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", grade);
		criarCliente(3, "Clinica Sintetica C", "ativo");
		responsavelDeC = usuarioDoCliente(3, USUARIO_DE_C, "cris.c", grade);
	}

	// --- apoio ---

	private MvcResult convidar(String token, String nome, String email, String perfil) {
		return pedirFora("POST", ROTA, token, "{\"nome\":\"" + nome + "\",\"email\":\"" + email + "\",\"perfil\":\"" + perfil + "\"}");
	}

	private MvcResult aceitar(String token, String senha) {
		return pedirFora("POST", ACEITAR, null, "{\"token\":\"" + token + "\",\"senha\":\"" + senha + "\"}");
	}

	private MvcResult reenviar(String sessao, long id) {
		return pedirFora("POST", ROTA + "/" + id + "/convite", sessao, null);
	}

	private MvcResult cancelar(String sessao, long id) {
		return pedirFora("DELETE", ROTA + "/" + id + "/convite", sessao, null);
	}

	private static String detalhe(MvcResult r) {
		return corpo(r).get("detail").asString();
	}

	/** O convite de Rita: devolve o token do link do e-mail que saiu. */
	private String convidarRita() {
		var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return carteiro.tokenDoUltimo();
	}

	private static long usuarioPorLogin(String login) {
		return Long.parseLong(comoSuperusuario("SELECT id FROM painel_usuario WHERE login = '" + login + "'"));
	}

	private static String codigosDoConvite() {
		return naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite'");
	}

	private static String usuariosComLogin(String login) {
		return comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE login = '" + login + "'");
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

	private void expurgar() {
		var parte = partes.stream().filter(p -> p.mensagemDeFalha().contains("cadastro")).findFirst().orElseThrow();
		ForaDoContexto.chamar(() -> parte.expurgar());
	}

	// --- CAE.1: convidar ---

	@Test
	void cae1_o_convite_cria_a_pessoa_grava_so_o_hash_e_manda_um_unico_email_sem_senha_nem_token_na_resposta() {
		var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(r)).isEqualTo(201);
		var chaves = new ArrayList<String>();
		corpo(r).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("email", "enviado");
		assertThat(corpo(r).get("email").asString()).isEqualTo("rita@clinica-b.example.com");
		assertThat(corpo(r).get("enviado").asBoolean()).isTrue();

		long id = usuarioPorLogin("rita@clinica-b.example.com");
		assertThat(comoSuperusuario("SELECT tenant_id || ':' || ativo || ':' || trocar_senha FROM painel_usuario WHERE id = " + id)).isEqualTo("2:true:true");
		assertThat(comoSuperusuario("SELECT string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = " + id))
				.isEqualTo(
						"agenda:editar,atendimento_bloqueios:ver,atendimento_conversas:editar,atendimento_envio:editar,atendimento_fila:ver,atendimento_indicadores:ver");

		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("rita@clinica-b.example.com");
		assertThat(email.html()).contains("https://app.deuretorno.com.br/admin/conta/convite#t=").contains("Clinica Sintetica B");
		String token = carteiro.tokenDoUltimo();
		assertThat(token).hasSize(43);
		assertThat(texto(r)).doesNotContain(token);
		// só o hash no banco, de 72 horas (relógio fixo: quinta 15/10/2026 14:30)
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND hash = '" + token + "'")).isEqualTo("0");
		assertThat(naCamadaTexto(
				"SELECT cliente_id || ':' || usuario_id || ':' || length(hash) || ':' || (usado_em IS NULL) FROM equipe.codigo WHERE tipo = 'convite'"))
				.isEqualTo("2:" + id + ":64:true");
		assertThat(naCamadaTexto("SELECT (expira_em - criado_em)::text FROM equipe.codigo WHERE tipo = 'convite'")).isEqualTo("3 days");
		// a senha que ninguém conhece: nada entra com a senha vazia nem com o e-mail
		assertThat(status(entrar("rita@clinica-b.example.com", "rita@clinica-b.example.com"))).isEqualTo(401);
	}

	// --- CAE.2: aceitar ---

	@Test
	void cae2_o_link_define_a_senha_abre_a_sessao_com_a_funcao_do_perfil_e_nao_vale_de_novo(CapturedOutput saida) {
		String token = convidarRita();
		var r = aceitar(token, SENHA);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var chaves = new ArrayList<String>();
		corpo(r).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("token", "expira_em");
		String sessao = corpo(r).get("token").asString();

		// a sessão é a da Rita, com o menu da Recepção (sem Equipe), e a troca obrigatória caiu
		var painel = corpo(obterFora("/api/cliente/painel", sessao));
		assertThat(painel.get("modo").asString()).isEqualTo("cliente");
		var menu = new ArrayList<String>();
		painel.get("menu").forEach(n -> menu.add(n.asString()));
		assertThat(menu).isNotEmpty().doesNotContain("equipe");
		long id = usuarioPorLogin("rita@clinica-b.example.com");
		assertThat(comoSuperusuario("SELECT trocar_senha || ':' || (ultimo_login_em IS NOT NULL) FROM painel_usuario WHERE id = " + id))
				.isEqualTo("false:true");
		assertThat(
				comoSuperusuario("SELECT count(*) FROM identidade_do_usuario WHERE usuario_id = " + id + " AND tipo = 'email' AND verificado_em IS NOT NULL"))
				.isEqualTo("1");
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND usado_em IS NULL")).isEqualTo("0");

		// entra pela tela de login com a senha escolhida; o link não vale uma segunda vez
		assertThat(status(entrar("rita@clinica-b.example.com", SENHA))).isEqualTo(200);
		var repetido = aceitar(token, "outra-senha-bem-forte-456");
		assertThat(status(repetido)).isEqualTo(410);
		assertThat(detalhe(repetido)).isEqualTo("link_vencido");
		assertThat(status(entrar("rita@clinica-b.example.com", "outra-senha-bem-forte-456"))).isEqualTo(401);
		assertThat(saida.getAll()).doesNotContain(token).doesNotContain(SENHA);
	}

	@Test
	void cae2_senha_que_nao_serve_da_422_e_nao_gasta_o_link() {
		String token = convidarRita();
		assertThat(status(aceitar(token, "curta"))).isEqualTo(422);
		assertThat(status(aceitar(token, "rita@clinica-b.example.com"))).isEqualTo(422);
		assertThat(status(aceitar(token, "x".repeat(129)))).isEqualTo(422);
		assertThat(status(pedirFora("POST", ACEITAR, null, "{\"token\":\"" + token + "\"}"))).isEqualTo(422);
		assertThat(status(aceitar(token, SENHA))).isEqualTo(200);
	}

	// --- CAE.3: link que não vale ---

	@Test
	void cae3_link_de_mais_de_72_horas_desconhecido_malformado_cancelado_ou_de_pessoa_desativada_da_410() {
		String vencido = convidarRita();
		relogio.definir(LocalDateTime.of(2026, 10, 18, 14, 31, 0));
		var r = aceitar(vencido, SENHA);
		assertThat(status(r)).isEqualTo(410);
		assertThat(detalhe(r)).isEqualTo("link_vencido");
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		// dentro do prazo, no último instante, ainda vale
		relogio.definir(LocalDateTime.of(2026, 10, 18, 14, 29, 59));
		assertThat(status(aceitar(vencido, SENHA))).isEqualTo(200);
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));

		assertThat(status(aceitar("A".repeat(43), SENHA))).isEqualTo(410);
		assertThat(status(aceitar("curto", SENHA))).isEqualTo(410);

		convidar(responsavelDeB, "Gil Gestao", "gil@clinica-b.example.com", "gestao");
		String doGil = carteiro.tokenDoUltimo();
		long gil = usuarioPorLogin("gil@clinica-b.example.com");
		assertThat(status(pedirFora("PUT", ROTA + "/" + gil, responsavelDeB, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE usuario_id = " + gil)).as("desativar descarta o convite").isEqualTo("0");
		assertThat(status(aceitar(doGil, SENHA))).isEqualTo(410);

		convidar(responsavelDeB, "Ivo Gestao", "ivo@clinica-b.example.com", "gestao");
		String doIvo = carteiro.tokenDoUltimo();
		assertThat(status(cancelar(responsavelDeB, usuarioPorLogin("ivo@clinica-b.example.com")))).isEqualTo(200);
		assertThat(status(aceitar(doIvo, SENHA))).isEqualTo(410);
		// um token de redefinição de senha não abre a rota do convite
		assertThat(status(aceitar(token("redefinicao"), SENHA))).isEqualTo(410);
	}

	/** Um token de outro tipo de código (o hash dele no banco) para provar que só o convite abre a rota. */
	private String token(String tipo) {
		return token(tipo, USUARIO_DE_B);
	}

	private String token(String tipo, long usuario) {
		String token = tipo.equals("convite") ? "C".repeat(43) : "B".repeat(43);
		String hash = sha256(token);
		naCamada("INSERT INTO equipe.codigo (tipo, hash, cliente_id, usuario_id, expira_em, criado_em) VALUES ('" + tipo + "', '" + hash + "', 2, "
				+ usuario
				+ ", now() + interval '1 hour', now())");
		return token;
	}

	private static String sha256(String texto) {
		try {
			return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
		}
		catch (java.security.NoSuchAlgorithmException erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- CAE.4: reenviar ---

	@Test
	void cae4_reenviar_manda_link_novo_e_o_anterior_deixa_de_valer() {
		String antigo = convidarRita();
		long id = usuarioPorLogin("rita@clinica-b.example.com");
		var r = reenviar(responsavelDeB, id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var chaves = new ArrayList<String>();
		corpo(r).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("email", "enviado");
		assertThat(carteiro.enviados()).hasSize(2);
		String novo = carteiro.tokenDoUltimo();
		assertThat(novo).isNotEqualTo(antigo);
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND usado_em IS NULL")).isEqualTo("1");
		assertThat(status(aceitar(antigo, SENHA))).isEqualTo(410);
		assertThat(status(aceitar(novo, SENHA))).isEqualTo(200);
		// quem já entrou não tem convite para reenviar
		assertThat(status(reenviar(responsavelDeB, id))).isEqualTo(404);
	}

	@Test
	void cae4_se_o_email_do_reenvio_falha_a_pessoa_segue_pendente_com_um_so_codigo_e_o_proximo_reenvio_funciona() {
		String antigo = convidarRita();
		long id = usuarioPorLogin("rita@clinica-b.example.com");
		carteiro.falhar();
		var r = reenviar(responsavelDeB, id);
		assertThat(status(r)).isEqualTo(503);
		assertThat(detalhe(r)).isEqualTo("email_indisponivel");
		// os anteriores saem antes do envio, na mesma transação do código novo: nunca dois links valendo
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND usado_em IS NULL")).isEqualTo("1");
		assertThat(status(aceitar(antigo, SENHA))).isEqualTo(410);
		carteiro.liberar();
		assertThat(status(reenviar(responsavelDeB, id))).isEqualTo(200);
		assertThat(status(aceitar(carteiro.tokenDoUltimo(), SENHA))).isEqualTo(200);
	}

	// --- CAE.5: cancelar ---

	@Test
	void cae5_cancelar_apaga_a_pessoa_e_o_codigo_e_o_email_pode_ser_convidado_de_novo() {
		String token = convidarRita();
		long id = usuarioPorLogin("rita@clinica-b.example.com");
		var r = cancelar(responsavelDeB, id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + id)).isEqualTo("0");
		assertThat(codigosDoConvite()).isEqualTo("0");
		assertThat(status(aceitar(token, SENHA))).isEqualTo(410);
		assertThat(status(cancelar(responsavelDeB, id))).isEqualTo(404);
		assertThat(status(convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao"))).isEqualTo(201);
		// quem já entrou não se cancela por aqui
		assertThat(status(aceitar(carteiro.tokenDoUltimo(), SENHA))).isEqualTo(200);
		assertThat(status(cancelar(responsavelDeB, usuarioPorLogin("rita@clinica-b.example.com")))).isEqualTo(404);
	}

	// --- CAE.6: e-mail fora do ar ---

	@Test
	void cae6_com_o_email_fora_do_ar_nada_fica_criado_e_nenhuma_senha_aparece() {
		for (Runnable parar : List.<Runnable>of(carteiro::desligar, carteiro::falhar)) {
			carteiro.zerar();
			parar.run();
			var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
			assertThat(status(r)).as(texto(r)).isEqualTo(503);
			assertThat(detalhe(r)).isEqualTo("email_indisponivel");
			assertThat(texto(r)).doesNotContain("senha_temporaria");
			assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("0");
			assertThat(codigosDoConvite()).isEqualTo("0");
			assertThat(carteiro.enviados()).isEmpty();
		}
		// passada a falha, o mesmo convite sai normalmente
		carteiro.zerar();
		assertThat(status(convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao"))).isEqualTo(201);
	}

	@Test
	void cae6_o_limite_de_emails_por_endereco_da_429_e_nada_fica_criado() {
		// 3 e-mails por hora para o mesmo endereço (os mesmos do "esqueci a senha"): cancelar entre um convite e outro não devolve a conta
		for (int i = 0; i < 3; i++) {
			assertThat(status(convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao"))).isEqualTo(201);
			assertThat(status(cancelar(responsavelDeB, usuarioPorLogin("rita@clinica-b.example.com")))).isEqualTo(200);
		}
		var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(r)).isEqualTo(429);
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("0");
		assertThat(codigosDoConvite()).isEqualTo("0");
		assertThat(carteiro.enviados()).hasSize(3);
	}

	// --- CAE.7: conta existente ---

	@Test
	void cae7_email_que_ja_e_conta_de_outro_cliente_ou_da_equipe_da_409_email_ja_tem_conta_sem_criar_nem_enviar_e_fica_na_auditoria() {
		usuarioDoCliente(3, 391, "dona@clinica-c.example.com", RECEPCAO);
		criarMembro("membro@deuretorno.example.com");
		var ok = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		carteiro.zerar();
		for (String existente : List.of("dona@clinica-c.example.com", "membro@deuretorno.example.com")) {
			var r = convidar(responsavelDeB, "Outra Pessoa", existente, "recepcao");
			assertThat(status(r)).as(existente).isEqualTo(409);
			assertThat(detalhe(r)).isEqualTo("email_ja_tem_conta");
			assertThat(carteiro.enviados()).isEmpty();
			assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2 AND login = '" + existente + "'")).isEqualTo("0");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE rota = '/api/cliente/usuarios' AND metodo = 'POST' AND status = 409"))
				.isEqualTo("2");
		assertThat(status(ok)).isEqualTo(201);
		assertThat(codigosDoConvite()).as("só o convite da Rita").isEqualTo("1");
		// quem já está na própria equipe: 409 com o texto de sempre
		var repetido = convidar(responsavelDeB, "Rita de Novo", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(repetido)).isEqualTo(409);
		assertThat(detalhe(repetido)).isEqualTo("Já existe um usuário com esse login");
	}

	@Test
	void cae7_outro_cliente_e_equipe_da_operacao_tem_a_mesma_resposta_sem_nada_que_distinga_os_dois() {
		usuarioDoCliente(3, 391, "dona@clinica-c.example.com", RECEPCAO);
		criarMembro("membro@deuretorno.example.com");
		var deOutroCliente = convidar(responsavelDeB, "Outra Pessoa", "dona@clinica-c.example.com", "recepcao");
		var daEquipe = convidar(responsavelDeB, "Outra Pessoa", "membro@deuretorno.example.com", "recepcao");
		assertThat(status(deOutroCliente)).isEqualTo(409);
		assertThat(status(daEquipe)).isEqualTo(409);
		assertThat(texto(daEquipe)).isEqualTo(texto(deOutroCliente));
		assertThat(daEquipe.getResponse().getHeaderNames()).containsExactlyInAnyOrderElementsOf(deOutroCliente.getResponse().getHeaderNames());
		// a auditoria que o cliente enxerga é a mesma: rota, método e status, sem o e-mail nem o motivo
		assertThat(comoSuperusuario(
				"SELECT count(DISTINCT row_to_json(a)::jsonb - 'id' - 'criado_em' - 'em') FROM painel_auditoria a WHERE rota = '/api/cliente/usuarios' AND status = 409"))
				.isEqualTo("1");
	}

	@Test
	void cae7_toda_tentativa_de_convite_conta_no_limite_por_responsavel_por_hora_e_depois_dele_429() {
		usuarioDoCliente(3, 391, "dona@clinica-c.example.com", RECEPCAO);
		for (int i = 0; i < 8; i++) {
			assertThat(status(convidar(responsavelDeB, "Outra Pessoa", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(409);
		}
		assertThat(status(convidar(responsavelDeB, "Outra Pessoa", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(429);
		// o limite é de cada responsável: o de outra clínica segue livre
		assertThat(status(convidar(responsavelDeC, "Rita", "rita@clinica-c.example.com", "recepcao"))).isEqualTo(201);
		assertThat(usuariosComLogin("dona@clinica-c.example.com")).isEqualTo("1");
	}

	@Test
	void cae7_o_limite_vale_tambem_por_cliente_10_por_hora_e_30_por_dia_somando_os_responsaveis() {
		usuarioDoCliente(3, 391, "dona@clinica-c.example.com", RECEPCAO);
		var grade = new LinkedHashMap<>(funcoesDoCliente());
		grade.put("cliente_config", "editar");
		grade.put("cliente_equipe", "editar");
		usuarioDoCliente(2, 292, "bia2.b", grade);
		String bia2 = tokenDoUsuario(292);
		for (int i = 0; i < 8; i++) {
			assertThat(status(convidar(responsavelDeB, "Outra", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(409);
		}
		for (int i = 0; i < 2; i++) {
			assertThat(status(convidar(bia2, "Outra", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(409);
		}
		// a segunda responsável tem só 2 tentativas, mas o cliente já fez 10 na hora
		assertThat(status(convidar(bia2, "Outra", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(429);
		assertThat(status(convidar(responsavelDeC, "Rita", "rita@clinica-c.example.com", "recepcao"))).as("outro cliente").isEqualTo(201);
		// por dia: mais 2 horas de 10 tentativas fecham 30; a seguinte, numa hora livre, ainda dá 429
		for (int hora = 1; hora <= 2; hora++) {
			relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0).plusMinutes(61L * hora));
			String a = tokenDoUsuario(USUARIO_DE_B);
			String b = tokenDoUsuario(292);
			for (int i = 0; i < 10; i++) {
				assertThat(status(convidar(i % 2 == 0 ? a : b, "Outra", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(409);
			}
		}
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0).plusMinutes(61L * 3));
		assertThat(status(convidar(tokenDoUsuario(USUARIO_DE_B), "Outra", "dona@clinica-c.example.com", "recepcao"))).isEqualTo(429);
	}

	@Test
	void cae4_aceitar_com_um_link_apaga_os_outros_convites_da_pessoa_e_ela_sai_de_pendente() {
		String token = convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		String outro = token("convite", rita);
		assertThat(status(aceitar(token, SENHA))).isEqualTo(200);
		assertThat(status(aceitar(outro, "outra-senha-bem-forte-456"))).isEqualTo(410);
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE usuario_id = " + rita + " AND usado_em IS NULL")).isEqualTo("0");
		var linha = new ArrayList<Boolean>();
		corpo(obterFora(ROTA, responsavelDeB)).forEach(p -> {
			if (p.get("login").asString().startsWith("rita@")) {
				linha.add(p.get("convite_pendente").asBoolean());
			}
		});
		assertThat(linha).containsExactly(false);
		// Cancelar convite não apaga quem já entrou
		assertThat(status(cancelar(responsavelDeB, rita))).isEqualTo(404);
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("1");
	}

	@Test
	void cae6_se_nem_desfazer_o_convite_da_certo_a_pessoa_fica_pendente_para_reenviar_e_o_503_nao_diz_nada_criado() {
		carteiro.falhar();
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.gatilho("sem_apagar_usuario", "BEFORE DELETE", "painel_usuario", null,
				"falha de teste ao apagar");
		try {
			var r = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
			assertThat(status(r)).isEqualTo(503);
			assertThat(detalhe(r)).isEqualTo("convite_pendente_sem_envio");
		}
		finally {
			br.com.confirmia.assistente.base.teste.PostgresDeTeste.removerGatilho("sem_apagar_usuario");
		}
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("1");
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		assertThat(corpo(obterFora(ROTA, responsavelDeB)).toString()).contains("\"convite_pendente\":true");
		carteiro.liberar();
		assertThat(status(reenviar(responsavelDeB, rita))).isEqualTo(200);
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND usado_em IS NULL")).isEqualTo("1");
		assertThat(status(aceitar(carteiro.tokenDoUltimo(), SENHA))).isEqualTo(200);
	}

	// --- CAE.8: lista ---

	@Test
	void cae8_a_lista_mostra_o_convite_pendente_vencido_tambem_e_o_expurgo_nao_o_apaga() {
		convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		var lista = corpo(obterFora(ROTA, responsavelDeB));
		var itens = new ArrayList<String>();
		lista.get(0).propertyNames().forEach(itens::add);
		assertThat(itens).containsExactly("id", "nome", "login", "perfil", "ativo", "ultimo_login_em", "convite_pendente", "convite_expira_em",
				"pode_desativar");
		var porLogin = new LinkedHashMap<String, tools.jackson.databind.JsonNode>();
		lista.forEach(p -> porLogin.put(p.get("login").asString(), p));
		assertThat(porLogin.get("rita@clinica-b.example.com").get("convite_pendente").asBoolean()).isTrue();
		assertThat(porLogin.get("rita@clinica-b.example.com").get("convite_expira_em").asString()).isEqualTo("2026-10-18T17:30:00Z");
		assertThat(porLogin.get("bia.b").get("convite_pendente").asBoolean()).isFalse();
		assertThat(porLogin.get("bia.b").get("convite_expira_em").isNull()).isTrue();

		// vencido (e depois de 7 dias de vencido) segue pendente: o expurgo poupa o convite que não foi usado
		relogio.definir(LocalDateTime.of(2026, 11, 20, 12, 0, 0));
		responsavelDeB = tokenDoUsuario(USUARIO_DE_B);
		expurgar();
		assertThat(codigosDoConvite()).isEqualTo("1");
		var depois = new LinkedHashMap<String, tools.jackson.databind.JsonNode>();
		corpo(obterFora(ROTA, responsavelDeB)).forEach(p -> depois.put(p.get("login").asString(), p));
		assertThat(depois.get("rita@clinica-b.example.com").get("convite_pendente").asBoolean()).isTrue();
		// reenviar recupera a pessoa e quem entrou deixa de ser pendente (o código usado sai no expurgo seguinte)
		assertThat(status(reenviar(responsavelDeB, rita))).isEqualTo(200);
		assertThat(status(aceitar(carteiro.tokenDoUltimo(), SENHA))).isEqualTo(200);
		var entrou = new LinkedHashMap<String, tools.jackson.databind.JsonNode>();
		corpo(obterFora(ROTA, responsavelDeB)).forEach(p -> entrou.put(p.get("login").asString(), p));
		assertThat(entrou.get("rita@clinica-b.example.com").get("convite_pendente").asBoolean()).isFalse();
		relogio.definir(LocalDateTime.of(2026, 12, 1, 12, 0, 0));
		expurgar();
		assertThat(codigosDoConvite()).isEqualTo("0");
	}

	@Test
	void cae8_quem_tem_convite_pendente_nao_recebe_senha_nova() {
		convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		var r = pedirFora("POST", ROTA + "/" + rita + "/senha", responsavelDeB, null);
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("convite_pendente");
	}

	// --- CAE.9: isolamento e permissão ---

	@Test
	void cae9_um_cliente_nao_reenvia_nem_cancela_o_convite_do_outro_e_o_link_so_vale_para_quem_o_recebeu() {
		String token = convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		assertThat(status(reenviar(responsavelDeC, rita))).isEqualTo(404);
		assertThat(status(cancelar(responsavelDeC, rita))).isEqualTo(404);
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("1");
		assertThat(corpo(obterFora(ROTA, responsavelDeC)).toString()).doesNotContain("rita@");
		assertThat(carteiro.enviados()).hasSize(1);
		// o link abre a conta do cliente B e só ela
		var r = aceitar(token, SENHA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_usuario WHERE id = " + rita)).isEqualTo("2");
	}

	@Test
	void cae9_com_o_email_fora_do_ar_o_id_de_outro_cliente_ou_que_nao_existe_segue_404_e_o_proprio_da_503() {
		convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		carteiro.desligar();
		assertThat(status(reenviar(responsavelDeC, rita))).isEqualTo(404);
		assertThat(status(reenviar(responsavelDeB, 999_999))).isEqualTo(404);
		assertThat(status(reenviar(responsavelDeB, rita))).isEqualTo(503);
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite' AND usado_em IS NULL")).isEqualTo("1");
	}

	@Test
	void cae9_a_recepcao_nao_convida_nao_reenvia_nem_cancela() {
		String token = convidarRita();
		long rita = usuarioPorLogin("rita@clinica-b.example.com");
		String recepcao = usuarioDoCliente(2, RECEPCAO_DE_B, "rosa.b", RECEPCAO);
		assertThat(status(convidar(recepcao, "Outra", "outra@clinica-b.example.com", "recepcao"))).isEqualTo(403);
		assertThat(status(reenviar(recepcao, rita))).isEqualTo(403);
		assertThat(status(cancelar(recepcao, rita))).isEqualTo(403);
		assertThat(usuariosComLogin("outra@clinica-b.example.com")).isEqualTo("0");
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(status(aceitar(token, SENHA))).isEqualTo(200);
	}

	@Test
	void cae9_a_equipe_da_operacao_no_ver_como_nao_convida_por_aqui() {
		String editar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "convidar a recepcao a pedido da clinica"));
		var r = convidar(editar, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("convite_so_do_responsavel");
		assertThat(usuariosComLogin("rita@clinica-b.example.com")).isEqualTo("0");
		assertThat(carteiro.enviados()).isEmpty();
	}

	@Test
	void cae9_o_perfil_acima_do_seu_e_o_limite_de_usuarios_valem_antes_do_envio() {
		var r = convidar(responsavelDeB, "Rita", "rita@clinica-b.example.com", "responsavel");
		assertThat(status(r)).isEqualTo(422);
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(status(convidar(responsavelDeB, "Rita", "nao-e-email", "recepcao"))).isEqualTo(422);
		assertThat(carteiro.enviados()).isEmpty();
	}

	// --- CAE.10: segredos ---

	@Test
	void cae10_o_token_e_a_senha_nao_vao_para_log_auditoria_banco_nem_resposta(CapturedOutput saida) {
		var convite = convidar(responsavelDeB, "Rita Recepcao", "rita@clinica-b.example.com", "recepcao");
		String token = carteiro.tokenDoUltimo();
		var reenvio = reenviar(responsavelDeB, usuarioPorLogin("rita@clinica-b.example.com"));
		String novo = carteiro.tokenDoUltimo();
		var aceito = aceitar(novo, SENHA);
		assertThat(status(aceito)).isEqualTo(200);
		for (String segredo : List.of(token, novo, SENHA)) {
			assertThat(saida.getAll()).doesNotContain(segredo);
			assertThat(texto(convite)).doesNotContain(segredo);
			assertThat(texto(reenvio)).doesNotContain(segredo);
			assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE row_to_json(painel_auditoria)::text LIKE '%" + segredo + "%'"))
					.isEqualTo("0");
			assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE senha_hash = '" + segredo + "'")).isEqualTo("0");
			assertThat(naCamadaTexto("SELECT count(*) FROM equipe.codigo WHERE hash = '" + segredo + "'")).isEqualTo("0");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE rota = '/api/cliente/usuarios' AND metodo = 'POST' AND status = 201"))
				.isEqualTo("1");
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE rota = '/api/cliente/usuarios/{id}/convite' AND metodo = 'POST' AND status = 200"))
				.isEqualTo("1");
	}
}
