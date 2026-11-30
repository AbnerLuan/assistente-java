package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** QA da C1 (CAC.6, D14): ataques ao portao do numero novo. Cliente B tem id 2, prefixo {@code atend-c2-}. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class NumeroDeClienteNovoQuebraQaTest extends NumerosComEvolution {

	private static final long B = 2;
	private long usuarioDeB;
	private long usuarioDeA;

	private void semear(Integer limite, boolean termo) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (" + B + ", 'B')");
		banco.semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('b@exemplo.com.br', 'B', 'x', false, now(), now())");
		banco.semearComoDono(B,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'b@exemplo.com.br'");
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome) VALUES (3, 'A')");
		banco.semearComoDono(3,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('a@exemplo.com.br', 'A', 'x', false, now(), now())");
		banco.semearComoDono(3,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'a@exemplo.com.br'");
		if (limite != null) {
			// Spec O, O7: o limite é o da função "Números de WhatsApp" (o mínimo é 1); o teto antigo da F3b não vale mais
			limiteDaFuncao(limite);
		}
		if (termo) {
			banco.semearComoDono(B,
					"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		}
		usuarioDeB = longo("SELECT id FROM painel_usuario WHERE tenant_id = " + B);
		usuarioDeA = longo("SELECT id FROM painel_usuario WHERE tenant_id = 3");
	}

	private static void limiteDaFuncao(int limite) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			s.execute("INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_em) VALUES (" + B
					+ ", 'numeros_whatsapp', true, " + limite
					+ ", 'Teste sintético', now())");
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static long longo(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private MvcResult como(long usuario, String metodo, String rota, String corpo) {
		var pedido = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), rota).header("Authorization",
				"Bearer " + tokenDoUsuario(usuario));
		if (corpo != null) {
			pedido.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	/**
	 * Spec P, P2, D8: ligar e desligar o número (PATCH) deixou de ser do usuário do cliente (403 "master") e ficou com a equipe: o pedido vai numa sessão de acesso "editar" da equipe a B,
	 * que passa pelos mesmos portões da C1 (limite e termo de risco) e pela validação do prefixo.
	 */
	private MvcResult pelaEquipeEmB(String metodo, String rota, String corpo) {
		return ForaDoContexto.chamar(() -> {
			String membro = assinar(CABECALHO,
					"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
					SEGREDO);
			var acesso = chamar(MockMvcRequestBuilders.post("/api/equipe/clientes/" + B + "/acesso").header("Authorization", "Bearer " + membro)
					.contentType(MediaType.APPLICATION_JSON).content("{\"modo\":\"editar\",\"motivo\":\"ajuste do numero a pedido do cliente\"}"));
			String token = corpo(acesso).get("token").asString();
			var pedido = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), rota).header("Authorization", "Bearer " + token);
			if (corpo != null) {
				pedido.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			}
			return chamar(pedido);
		});
	}

	private MvcResult comoB(String rota, String instancia) {
		return como(usuarioDeB, "POST", rota, json("instancia", instancia, "apelido", "B"));
	}

	private int statusOuExcecao(String rota, String instancia) {
		try {
			return status(comoB(rota, instancia));
		}
		catch (RuntimeException | Error e) {
			return -1;
		}
	}

	private static String json(String k1, String v1, String k2, String v2) {
		return "{\"" + k1 + "\":" + tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(v1) + ",\"" + k2 + "\":"
				+ tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(v2) + "}";
	}

	private long ativosDeB() {
		return longo("SELECT count(*) FROM numero WHERE tenant_id = " + B + " AND ativo");
	}

	private long numerosDeB() {
		return longo("SELECT count(*) FROM numero WHERE tenant_id = " + B);
	}

	// --- prefixo ---

	@Test
	void cac6_prefixo_hostil_da_422_antes_da_evolution_nas_duas_rotas() {
		semear(10, true);
		List<String> hostis = List.of("atend-c2", "atend-c02-1", "atend-c-2-1", "atend-c3-1", "atend-c1-1", "atend-c2_1", "atend-c2.1", "atend-c2-1\n",
				"atend-c2-1 ",
				" atend-c2-1", "ATEND-C2-1", "atend-c2-\u00E7", "atend-c2-\uFF11", "xatend-c2-1", "atend-c2-1-atend-c3-1".substring(0, 0) + "c2-1",
				"atend-c2-" + "a".repeat(32),
				"atend-teste", "atend-c22-1", "atend-c%32-1");
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			for (String instancia : hostis) {
				int s = statusOuExcecao(rota, instancia);
				assertThat(s).as(rota + " [" + instancia.replace("\n", "\\n") + "]").isEqualTo(422);
			}
		}
		assertThat(evo.pedidos()).as("nada chegou a Evolution").isEmpty();
		assertThat(numerosDeB()).isZero();
	}

	@Test
	void cac6_o_limite_exato_de_40_caracteres_passa_e_41_da_422() {
		semear(10, true);
		String de40 = "atend-c2-" + "a".repeat(40 - 9);
		String de41 = de40 + "a";
		assertThat(de40).hasSize(40);
		assertThat(statusOuExcecao("/api/numeros", de41)).isEqualTo(422);
		assertThat(statusOuExcecao("/api/numeros/conectar-novo", de41)).isEqualTo(422);
		assertThat(statusOuExcecao("/api/numeros", de40)).isEqualTo(201);
		assertThat(statusOuExcecao("/api/numeros/conectar-novo", "atend-c2-" + "b".repeat(31))).isEqualTo(201);
	}

	@Test
	void cac6_o_cliente_a_nao_usa_o_prefixo_do_b_nem_o_b_o_do_a() {
		semear(10, true);
		banco("INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')", 3);
		var r = como(usuarioDeA, "POST", "/api/numeros", json("instancia", "atend-c2-1", "apelido", "A"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).contains("atend-c3-").doesNotContain("atend-c2-");
		assertThat(status(como(usuarioDeA, "POST", "/api/numeros", json("instancia", "atend-c3-1", "apelido", "A")))).isEqualTo(201);
		// a mensagem de 422 do B nao revela o prefixo do A
		assertThat(texto(comoB("/api/numeros", "atend-c3-1"))).doesNotContain("atend-c3-");
	}

	private void banco(String sql, long cliente) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente, sql);
	}

	// --- termo de risco ---

	@Test
	void cac6_so_o_termo_de_risco_vigente_do_proprio_cliente_destrava() {
		semear(10, false);
		// outro documento ou o aceite de outro cliente nao valem (versao anterior: W4, ver PortaoDoTermoTest e PortaoDoTermoComNovoAceiteTest)
		banco("INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termos-de-uso', '1', 'x', now(), 'manual')", B);
		banco("INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')", 3);
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			var r = comoB(rota, "atend-c2-1");
			assertThat(status(r)).as(rota).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		}
		assertThat(evo.pedidos()).isEmpty();
		banco("INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')", B);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-1")).isEqualTo(201);
	}

	@Test
	void cac6_instancia_sem_prefixo_ganha_422_antes_do_409_do_termo_e_do_limite() {
		semear(1, false);
		var r = comoB("/api/numeros", "atend-c3-1");
		assertThat(status(r)).as("prefixo antes de limite e termo").isEqualTo(422);
	}

	// --- limite ---

	@Test
	void cac6_o_limite_da_funcao_barra_com_403_e_numero_inativo_nao_conta() {
		semear(1, true);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-1")).isEqualTo(201);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-2")).isEqualTo(403);
		// a equipe sobe o limite para 2 (a última linha da função é a que vale)
		limiteDaFuncao(2);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-2")).isEqualTo(201);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-3")).isEqualTo(403);
		// desativar libera uma vaga
		long id = longo("SELECT id FROM numero WHERE tenant_id = " + B + " ORDER BY id LIMIT 1");
		assertThat(status(pelaEquipeEmB("PATCH", "/api/numeros/" + id, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-3")).isEqualTo(201);
	}

	@Test
	void cac6_reativar_um_numero_inativo_nao_passa_do_limite_de_numeros_ativos() {
		semear(1, true);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-1")).isEqualTo(201);
		long primeiro = longo("SELECT id FROM numero WHERE tenant_id = " + B);
		assertThat(status(pelaEquipeEmB("PATCH", "/api/numeros/" + primeiro, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-2")).isEqualTo(201);
		// reativa o primeiro: agora seriam 2 ativos com teto 1
		var r = pelaEquipeEmB("PATCH", "/api/numeros/" + primeiro, "{\"ativo\":true}");
		assertThat(ativosDeB()).as("ativos depois de reativar com teto 1 (PATCH " + status(r) + " " + texto(r) + ")").isEqualTo(1);
	}

	@Test
	void cac6_o_patch_nao_muda_a_instancia_para_fora_do_prefixo() {
		semear(5, true);
		assertThat(statusOuExcecao("/api/numeros", "atend-c2-1")).isEqualTo(201);
		long id = longo("SELECT id FROM numero WHERE tenant_id = " + B);
		var r = pelaEquipeEmB("PATCH", "/api/numeros/" + id, "{\"instancia\":\"atend-c3-1\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(longo("SELECT count(*) FROM numero WHERE instancia = 'atend-c2-1'")).isEqualTo(1);
	}

	// --- concorrencia por outro caminho ---

	@Test
	void cac6_cadastrar_e_conectar_novo_ao_mesmo_tempo_com_teto_1_terminam_com_um_ativo_e_sem_instancia_orfa() throws Exception {
		for (int rodada = 0; rodada < 3; rodada++) {
			evo.zerar();
			PostgresDeTeste.restaurarFalhas();
			if (rodada == 0) {
				semear(1, true);
			}
			else {
				banco("UPDATE numero SET ativo = false", B);
			}
			String a = "atend-c2-c" + rodada;
			String b = "atend-c2-n" + rodada;
			var largada = new CountDownLatch(1);
			try (var executor = Executors.newFixedThreadPool(2)) {
				Callable<Integer> cadastro = () -> {
					largada.await();
					return statusOuExcecao("/api/numeros", a);
				};
				Callable<Integer> conectar = () -> {
					largada.await();
					return statusOuExcecao("/api/numeros/conectar-novo", b);
				};
				Future<Integer> f1 = executor.submit(cadastro);
				Future<Integer> f2 = executor.submit(conectar);
				largada.countDown();
				int s1 = f1.get();
				int s2 = f2.get();
				assertThat(List.of(s1, s2)).as("rodada " + rodada).containsExactlyInAnyOrder(201, 403);
				assertThat(ativosDeB()).as("ativos na rodada " + rodada).isEqualTo(1);
				// a instancia do conectar-novo so existe na Evolution se ele ganhou; se perdeu foi desfeita
				boolean conectarGanhou = s2 == 201;
				assertThat(evo.instancias().containsKey(b)).as("instancia do conectar-novo na Evolution (ganhou=" + conectarGanhou + ")")
						.isEqualTo(conectarGanhou);
			}
		}
	}

	@Test
	void cac6_cadastrar_e_conectar_novo_com_o_mesmo_nome_ao_mesmo_tempo_dao_um_so_numero() throws Exception {
		semear(5, true);
		var largada = new CountDownLatch(1);
		var codigos = new ArrayList<Integer>();
		try (var executor = Executors.newFixedThreadPool(4)) {
			var futuros = new ArrayList<Future<Integer>>();
			for (int i = 0; i < 4; i++) {
				String rota = i % 2 == 0 ? "/api/numeros" : "/api/numeros/conectar-novo";
				futuros.add(executor.submit(() -> {
					largada.await();
					return statusOuExcecao(rota, "atend-c2-mesmo");
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				codigos.add(f.get());
			}
		}
		assertThat(codigos.stream().filter(c -> c == 201).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 500 || c == -1).count()).as(codigos.toString()).isZero();
		assertThat(numerosDeB()).isEqualTo(1);
	}

	// --- Evolution fora do ar no meio ---

	@Test
	void cac6_evolution_fora_do_ar_na_criacao_nao_grava_numero_nem_gasta_a_vaga() {
		semear(1, true);
		evo.falhar("create", "500");
		var r = comoB("/api/numeros/conectar-novo", "atend-c2-1");
		assertThat(status(r)).as(texto(r)).isGreaterThanOrEqualTo(500);
		assertThat(numerosDeB()).isZero();
		evo.curar("create");
		assertThat(status(comoB("/api/numeros/conectar-novo", "atend-c2-1"))).as("a vaga nao foi gasta pela falha").isEqualTo(201);
	}

	@Test
	void cac6_evolution_que_falha_no_webhook_depois_de_criar_desfaz_o_numero_e_a_instancia() {
		semear(1, true);
		evo.falhar("webhook", "500");
		var r = comoB("/api/numeros/conectar-novo", "atend-c2-1");
		assertThat(status(r)).as(texto(r)).isGreaterThanOrEqualTo(500);
		assertThat(numerosDeB()).as("numero desfeito").isZero();
		assertThat(evo.instancias()).as("instancia desfeita na Evolution").doesNotContainKey("atend-c2-1");
		evo.curar("webhook");
		assertThat(status(comoB("/api/numeros/conectar-novo", "atend-c2-1"))).as("a vaga nao foi gasta").isEqualTo(201);
	}

	@Test
	void cac6_cadastro_com_evolution_fora_do_ar_grava_com_webhook_false_e_ocupa_a_vaga() {
		semear(1, true);
		evo.falhar("webhook", "500");
		var r = comoB("/api/numeros", "atend-c2-1");
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isFalse();
		assertThat(status(comoB("/api/numeros", "atend-c2-2"))).isEqualTo(403);
	}

	@Test
	void cac6_instancia_do_prefixo_que_ja_existe_na_evolution_da_409_sem_gravar() {
		semear(3, true);
		evo.instancia("atend-c2-orfa", "close", null);
		var r = comoB("/api/numeros/conectar-novo", "atend-c2-orfa");
		assertThat(status(r)).isEqualTo(409);
		assertThat(numerosDeB()).isZero();
		assertThat(evo.instancias()).as("a instancia que nao era nossa nao foi apagada").containsKey("atend-c2-orfa");
	}

	// --- permissao ---

	@Test
	void cac6_sem_sessao_ou_sem_permissao_de_numeros_o_portao_nem_e_alcancado() {
		semear(3, true);
		var sem = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post("/api/numeros").contentType(MediaType.APPLICATION_JSON)
				.content(json("instancia", "atend-c2-1", "apelido", "x"))));
		assertThat(status(sem)).isEqualTo(401);
		banco("DELETE FROM painel_permissao", B);
		var r = comoB("/api/numeros", "atend-c2-1");
		assertThat(status(r)).isEqualTo(403);
		assertThat(numerosDeB()).isZero();
	}
}
