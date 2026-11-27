package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAV.10 (isolamento entre clientes, RLS): A e B com a retomada ligada; o laço dá uma volta em cada cliente ativo e cada um envia só pelas próprias
 * conversas e números; o cliente suspenso não envia; a falha de A não para B; a retomada e o teto de A não valem para B; o usuário de B não alcança a retomada pela rota
 * da equipe (403) e a equipe em sessão de acesso a B alcança só a de B. (A rota {@code GET /api/cliente/retomadas} e a tela são da fatia P, que não está neste repositório.)
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class RetomadaEntreClientesTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);
	private static final long NUMERO_DE_B = 201;
	private static final long USUARIO_DE_B = 290;
	private static final String INSTANCIA_DE_B = "atend-cliente-b";
	private static final String JID_DE_B_DONO = "5500000000031@s.whatsapp.net";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, telefone, criado_em) VALUES (" + NUMERO_DE_B + ", '" + INSTANCIA_DE_B
						+ "', 'B', false, true, 'conectado', '5500000000031', now())",
				"INSERT INTO atendimento_config (numero_id, modo, fuso, atualizado_em) VALUES (" + NUMERO_DE_B + ", 'ia_primeiro', 'America/Sao_Paulo', now())",
				"INSERT INTO retomada_config (numero_id, ligada, tentativas_json, atualizado_em) VALUES (" + NUMERO_DE_B + ", true, '"
						+ TENTATIVAS.replace("'", "''") + "'::jsonb, now())");
		evo.instancia(INSTANCIA_DE_B, "open", JID_DE_B_DONO);
		banco.semearComoDono(2,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + USUARIO_DE_B
						+ ", 'usuario-b', 'Usuario B', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", 'atendimento_config', 'editar')");
	}

	/** Uma conversa retomável do cliente B (ids 2xx), com a última mensagem da IA na segunda 18:30 (-03:00). */
	private void conversaDeB(long id, String jid) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + id + ", "
						+ NUMERO_DE_B + ", '" + jid + "', 'B', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + id + ", 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + jid
						+ "', 'user', 'oi de B', '2026-10-12T18:00:00-03:00')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + jid
						+ "', 'assistant', 'ola de B', '2026-10-12T18:30:00-03:00')");
	}

	private long doBancoLong(String sql) {
		return Long.parseLong(doBanco(sql));
	}

	private int voltaDeTodos() {
		return ForaDoContexto.chamar(laco::voltarEmCadaCliente);
	}

	private List<Enviado> enviosPor(String instancia) {
		return todosOsEnvios().stream().filter(e -> e.instancia().equals(instancia)).toList();
	}

	@Test
	void cav10_1_cada_cliente_envia_so_pelas_proprias_conversas_e_numeros_mesmo_com_o_mesmo_jid() {
		retomavel(CLI);
		conversaDeB(201, CLI); // o mesmo contato (jid) nos dois clientes
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).isEqualTo(2);
		assertThat(enviosPor("atend-a")).extracting(Enviado::number).containsExactly(CLI);
		assertThat(enviosPor(INSTANCIA_DE_B)).extracting(Enviado::number).containsExactly(CLI);
		assertThat(todosOsEnvios()).hasSize(2);
		assertThat(doBancoLong("SELECT count(*) FROM retomada_envio WHERE tenant_id = 1")).isEqualTo(1);
		assertThat(doBancoLong("SELECT count(*) FROM retomada_envio WHERE tenant_id = 2")).isEqualTo(1);
		assertThat(doBancoLong("SELECT count(*) FROM retomada_envio r JOIN conversa c ON c.tenant_id = r.tenant_id AND c.id = r.conversa_id "
				+ "JOIN numero n ON n.tenant_id = c.tenant_id AND n.id = c.numero_id WHERE n.instancia = 'atend-a' AND r.tenant_id = 1")).isEqualTo(1);
		assertThat(doBancoLong("SELECT count(*) FROM retomada_envio r JOIN conversa c ON c.tenant_id = r.tenant_id AND c.id = r.conversa_id "
				+ "JOIN numero n ON n.tenant_id = c.tenant_id AND n.id = c.numero_id WHERE n.instancia = '" + INSTANCIA_DE_B + "' AND r.tenant_id = 2"))
				.isEqualTo(1);
		// as mensagens e os eventos da retomada ficaram cada um no seu cliente
		assertThat(doBancoLong("SELECT count(*) FROM atendimento_evento WHERE tipo = 'retomada_enviada' AND tenant_id = 1")).isEqualTo(1);
		assertThat(doBancoLong("SELECT count(*) FROM atendimento_evento WHERE tipo = 'retomada_enviada' AND tenant_id = 2")).isEqualTo(1);
	}

	@Test
	void cav10_2_cliente_suspenso_nao_envia_e_o_outro_continua() {
		retomavel(CLI);
		conversaDeB(201, CLI2);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE cliente SET situacao = 'suspenso' WHERE id = 2");
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).isEqualTo(1);
		assertThat(enviosPor(INSTANCIA_DE_B)).isEmpty();
		assertThat(doBancoLong("SELECT count(*) FROM retomada_envio WHERE tenant_id = 2")).isZero();
		// reativado, B sai na volta seguinte (nada foi cancelado)
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE cliente SET situacao = 'ativo' WHERE id = 2");
		relogio.definir(QUARTA_12H.plusMinutes(1));
		assertThat(voltaDeTodos()).isEqualTo(1);
		assertThat(enviosPor(INSTANCIA_DE_B)).extracting(Enviado::number).containsExactly(CLI2);
	}

	@Test
	void cav10_3_cliente_encerrado_tambem_nao_envia() {
		conversaDeB(201, CLI2);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE cliente SET situacao = 'encerrado' WHERE id = 2");
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).isZero();
		assertThat(todosOsEnvios()).isEmpty();
	}

	@Test
	void cav10_4_a_falha_de_a_com_excecao_na_reserva_nao_para_b() {
		retomavel(CLI);
		conversaDeB(201, CLI2);
		PostgresDeTeste.gatilho("vr_boom_de_a", "BEFORE INSERT", "retomada_envio", "NEW.tenant_id = 1", "falha simulada no cliente A");
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).as("A falha (exceção na reserva), B envia").isEqualTo(1);
		assertThat(enviosPor("atend-a")).isEmpty();
		assertThat(enviosPor(INSTANCIA_DE_B)).extracting(Enviado::number).containsExactly(CLI2);
		assertThat(log.tem("ERROR", "Retomada")).as("a falha de A foi para o log").isTrue();
		assertThat(log.tudo()).as("e o texto do contato não").doesNotContain("Oi! Ainda posso te ajudar?");
	}

	@Test
	void cav10_5_a_falha_da_evolution_de_a_pausa_so_a_a_e_b_segue() {
		for (int i = 0; i < 4; i++) {
			evo.sendTextDoDestino(jidN(10 + i), "400");
			retomavel(numA, jidN(10 + i), SEGUNDA_1830);
		}
		conversaDeB(201, CLI2);
		conversaDeB(202, jidN(40));
		relogio.definir(QUARTA_12H);
		for (int minuto = 0; minuto < 10; minuto++) {
			relogio.definir(QUARTA_12H.plusMinutes(minuto));
			voltaDeTodos();
		}
		assertThat(doBanco("SELECT pausada_por FROM retomada_config WHERE tenant_id = 1")).isEqualTo("falhas");
		assertThat(doBanco("SELECT coalesce(pausada_por, 'nenhuma') FROM retomada_config WHERE tenant_id = 2")).isEqualTo("nenhuma");
		assertThat(doBancoLong("SELECT falhas_seguidas FROM retomada_config WHERE tenant_id = 2")).isZero();
		assertThat(enviosPor(INSTANCIA_DE_B)).hasSize(2);
	}

	@Test
	void cav10_6_o_teto_por_dia_de_a_nao_vale_para_b() {
		limite("retomadas_por_dia", 1);
		retomavel(numA, jidN(10), SEGUNDA_1830);
		retomavel(numA, jidN(11), SEGUNDA_1830);
		conversaDeB(201, CLI2);
		conversaDeB(202, jidN(40));
		for (int minuto = 0; minuto < 6; minuto++) {
			relogio.definir(QUARTA_12H.plusMinutes(minuto));
			voltaDeTodos();
		}
		assertThat(enviosPor("atend-a")).as("A tem teto 1").hasSize(1);
		assertThat(enviosPor(INSTANCIA_DE_B)).as("B tem o padrão (30)").hasSize(2);
	}

	@Test
	void cav10_7_a_marca_sem_retomada_de_b_nao_vale_para_o_mesmo_jid_em_a() {
		retomavel(CLI);
		conversaDeB(201, CLI);
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (" + NUMERO_DE_B + ", '" + CLI + "', 'painel', now())");
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).isEqualTo(1);
		assertThat(enviosPor("atend-a")).extracting(Enviado::number).containsExactly(CLI);
		assertThat(enviosPor(INSTANCIA_DE_B)).isEmpty();
	}

	@Test
	void cav10_8_a_retomada_ligada_so_em_a_nao_liga_b_e_vice_versa() {
		jdbc.sql("DELETE FROM retomada_config").update(); // A desligada (sem linha)
		retomavel(CLI);
		conversaDeB(201, CLI2);
		relogio.definir(QUARTA_12H);
		assertThat(voltaDeTodos()).isEqualTo(1);
		assertThat(enviosPor("atend-a")).isEmpty();
		assertThat(enviosPor(INSTANCIA_DE_B)).hasSize(1);
	}

	private String retomadaDe(long numeroId) {
		return doBanco("SELECT to_jsonb(r)::text FROM retomada_config r WHERE numero_id = " + numeroId);
	}

	/** O token de uma sessão de acesso da equipe ao cliente B (como nos testes da F4b). */
	private String acessoDaEquipeEmB(String modo) {
		String membro = assinar(CABECALHO,
				"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
				SEGREDO);
		var aberto = ForaDoContexto.chamar(() -> mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.post("/api/equipe/clientes/2/acesso").header("Authorization", "Bearer " + membro).contentType("application/json")
				.content(("{\"modo\":\"" + modo + "\",\"motivo\":\"configurar a retomada\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8))).andReturn());
		assertThat(status(aberto)).isEqualTo(201);
		return corpo(aberto).get("token").asString();
	}

	/**
	 * As rotas {@code /api/atendimento/numeros/{id}/retomada} são da equipe (função técnica {@code atendimento_config}, spec P, D5): o usuário do cliente B, que não
	 * é a instalação, recebe 403 nelas, no número de A e no próprio. O cliente edita a própria retomada pelas rotas {@code /api/cliente/...} da fatia P. A equipe,
	 * em sessão de acesso a B, é quem alcança o número de B (e nunca o de A).
	 */
	@Test
	void cav10_9_o_usuario_de_b_nao_ve_nem_grava_a_retomada_de_a_e_a_equipe_em_b_so_alcanca_a_de_b() {
		String tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		String antesDeA = retomadaDe(numA);
		String antesDeB = retomadaDe(NUMERO_DE_B);
		String gravar = "{\"ligada\":false,\"tentativas\":[{\"apos_dias\":1,\"texto\":\"hackeado\"}]}";
		// (a) o usuário do cliente B: 403 nas duas rotas, para o número de A e para o próprio, e nada muda no banco
		for (long numero : new long[]{numA, NUMERO_DE_B, 999_999}) {
			assertThat(status(ForaDoContexto.chamar(() -> get(ROTA.formatted(numero), tokenDeB)))).as("GET " + numero).isEqualTo(403);
			assertThat(status(ForaDoContexto.chamar(() -> put(ROTA.formatted(numero), tokenDeB, gravar)))).as("PUT " + numero).isEqualTo(403);
		}
		assertThat(retomadaDe(numA)).isEqualTo(antesDeA);
		assertThat(retomadaDe(NUMERO_DE_B)).isEqualTo(antesDeB);
		// (b) a equipe com acesso de edição a B: 404 igual para o número de A e para um que não existe; 200 no de B
		String acesso = acessoDaEquipeEmB("editar");
		var deA = ForaDoContexto.chamar(() -> get(ROTA.formatted(numA), acesso));
		var inexistente = ForaDoContexto.chamar(() -> get(ROTA.formatted(999_999), acesso));
		assertThat(status(deA)).isEqualTo(404);
		assertThat(texto(deA).replace(String.valueOf(numA), "{ID}")).isEqualTo(texto(inexistente).replace("999999", "{ID}"));
		assertThat(status(ForaDoContexto.chamar(() -> put(ROTA.formatted(numA), acesso, gravar)))).isEqualTo(404);
		assertThat(retomadaDe(numA)).isEqualTo(antesDeA);
		assertThat(status(ForaDoContexto.chamar(() -> get(ROTA.formatted(NUMERO_DE_B), acesso)))).isEqualTo(200);
		var proprio = ForaDoContexto.chamar(() -> put(ROTA.formatted(NUMERO_DE_B), acesso,
				"{\"tentativas\":[{\"apos_dias\":2,\"texto\":\"texto do B\"}]}"));
		assertThat(status(proprio)).isEqualTo(200);
		assertThat(json(proprio).path("tentativas").get(0).path("texto").asString()).isEqualTo("texto do B");
		assertThat(retomadaDe(numA)).isEqualTo(antesDeA);
		assertThat(doBanco("SELECT tentativas_json::text FROM retomada_config WHERE tenant_id = 2")).contains("texto do B");
	}

	@Test
	void cav10_10_a_aplicacao_sem_cliente_na_conexao_nao_le_nem_grava_as_tabelas_da_retomada() throws Exception {
		retomavel(CLI);
		var semCliente = PostgresDeTeste.compartilhado().comoAppSemCliente();
		for (String tabela : List.of("retomada_config", "retomada_envio", "contato_sem_retomada")) {
			try (var c = semCliente.getConnection(); var s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM " + tabela)) {
				rs.next();
				assertThat(rs.getLong(1)).as(tabela).isZero();
			}
		}
	}
}
