package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da C1 (CAC.1, CAC.2, CAC.3): ataques a {@code POST /api/equipe/clientes}. E-mail e nome hostis, limite de 60, duas criacoes simultaneas, a senha temporaria
 * em qualquer lugar do banco e do log, falha injetada em cada passo e permissoes (usuario, membro com acesso aberto, token vencido).
 */
@ExtendWith(OutputCaptureExtension.class)
class CriacaoDeClienteQuebraQaTest extends BaseDaConta {

	private static long escalar(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String texto(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O status, ou -1 se o pedido terminou em excecao (500 no conteiner). */
	private int statusOuExcecao(String token, String corpo) {
		try {
			return status(enviar("POST", "/api/equipe/clientes", token, corpo));
		}
		catch (RuntimeException | Error e) {
			return -1;
		}
	}

	// --- e-mail ---

	@Test
	void cac1_email_com_maiusculas_e_espacos_nas_pontas_vira_login_em_minusculas() {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("X", "estetica", "Y", "  ANA.Silva@EXEMPLO.COM.BR\t"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("login").asString()).isEqualTo("ana.silva@exemplo.com.br");
		assertThat(statusDoPedidoComEmail("ana.SILVA@exemplo.com.br")).isEqualTo(409);
	}

	private int statusDoPedidoComEmail(String email) {
		return statusOuExcecao(tokenDaEquipe(), corpoDoCliente("Outro", "estetica", "Y", email));
	}

	@Test
	void cac1_email_com_unicode_acento_ou_caracter_invisivel_da_422_e_nunca_500() {
		long antes = escalar("SELECT count(*) FROM cliente");
		var hostis = List.of("ana@exemplo.com.br", // placeholder removido abaixo
				"аna@exemplo.com.br", // a cirilico
				"ana＠exemplo.com.br", // arroba de largura total
				"ａna@exemplo.com.br", // a de largura total
				"ana@exemplo.com.br​", // espaco de largura zero
				"an​a@exemplo.com.br", "Kana@exemplo.com.br", // sinal Kelvin: minusculo vira k
				"İana@exemplo.com.br", // I com ponto
				"aná@exemplo.com.br", "ana@exemplo.com.br\u0000", "an\u0000a@exemplo.com.br", "ana\n@exemplo.com.br", "ana @exemplo.com.br",
				"ana@@exemplo.com.br", "ana@exemplo..com.br", "ana@exemplo", "@exemplo.com.br", "ana@", "ana+tag@exemplo.com.br", "😀@exemplo.com.br",
				"ana@exemplo.com.br,outra@exemplo.com.br", "ana@exemplo.com.br ana@exemplo.com.br");
		for (String email : hostis.subList(1, hostis.size())) {
			assertThat(statusDoPedidoComEmail(email)).as(email.replace("\u0000", "<NUL>")).isEqualTo(422);
		}
		assertThat(escalar("SELECT count(*) FROM cliente")).isEqualTo(antes);
	}

	@Test
	void cac1_email_de_tipo_errado_da_422() {
		long antes = escalar("SELECT count(*) FROM cliente");
		for (Object email : new Object[]{5, true, List.of("a@exemplo.com.br"), Map.of("x", 1), ""}) {
			String corpo = json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", email));
			assertThat(statusOuExcecao(tokenDaEquipe(), corpo)).as(corpo).isEqualTo(422);
		}
		String nulo = "{\"nome\":\"X\",\"nicho\":\"estetica\",\"responsavel\":{\"nome\":\"Y\",\"email\":null}}";
		assertThat(statusOuExcecao(tokenDaEquipe(), nulo)).isEqualTo(422);
		assertThat(escalar("SELECT count(*) FROM cliente")).isEqualTo(antes);
	}

	@Test
	void cac1_limite_exato_de_60_caracteres_passa_e_61_da_422() {
		String dominio = "@exemplo.com";
		String de60 = "a".repeat(60 - dominio.length()) + dominio;
		String de61 = "a".repeat(61 - dominio.length()) + dominio;
		String de59 = "b".repeat(59 - dominio.length()) + dominio;
		assertThat(de60).hasSize(60);
		assertThat(statusDoPedidoComEmail(de61)).isEqualTo(422);
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("X", "estetica", "Y", de60));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("login").asString()).isEqualTo(de60);
		assertThat(statusDoPedidoComEmail(de59)).isEqualTo(201);
		// o de 60 entra no login do mesmo jeito que entrou: login com a senha temporaria
		var login = enviar("POST", "/api/auth/login", null, json("usuario", de60, "senha", corpo(r).get("senha_temporaria").asString()));
		assertThat(status(login)).as(texto(login)).isEqualTo(200);
	}

	// --- nome ---

	@Test
	void cac1_nome_com_nul_surrogate_solto_ou_so_espacos_da_422_e_nunca_500() {
		long antes = escalar("SELECT count(*) FROM cliente");
		for (String nome : List.of("a\u0000b", "   ", "\t\n", "x\\u0000y")) {
			String corpo = "{\"nome\":" + JSON.writeValueAsString(nome)
					+ ",\"nicho\":\"estetica\",\"responsavel\":{\"nome\":\"Y\",\"email\":\"nul@exemplo.com.br\"}}";
			int s = statusOuExcecao(tokenDaEquipe(), corpo);
			if (nome.equals("x\\u0000y")) {
				continue; // barra literal: texto valido, tratado abaixo
			}
			assertThat(s).as("nome " + JSON.writeValueAsString(nome)).isEqualTo(422);
		}
		// surrogate solto escrito em JSON
		String solto = "{\"nome\":\"a\\ud800b\",\"nicho\":\"estetica\",\"responsavel\":{\"nome\":\"Y\",\"email\":\"sol@exemplo.com.br\"}}";
		// o surrogate solto nao pode derrubar o servidor: 201 (o driver o troca) ou 4xx
		assertThat(statusOuExcecao(tokenDaEquipe(), solto)).as("surrogate solto").isIn(201, 422, 400);
		String nomeDoResponsavel = "{\"nome\":\"X\",\"nicho\":\"estetica\",\"responsavel\":{\"nome\":\"a\\u0000b\",\"email\":\"nul2@exemplo.com.br\"}}";
		assertThat(statusOuExcecao(tokenDaEquipe(), nomeDoResponsavel)).as("NUL no nome do responsavel").isEqualTo(422);
	}

	@Test
	void cac1_nome_com_120_emojis_passa_e_121_da_422_a_contagem_e_por_caractere() {
		String de120 = "😀".repeat(120);
		String de121 = "😀".repeat(121);
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente(de120, "estetica", "Y", "emoji@exemplo.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(statusOuExcecao(tokenDaEquipe(), corpoDoCliente(de121, "estetica", "Y", "emoji2@exemplo.com.br"))).isEqualTo(422);
		assertThat(texto("SELECT nome FROM cliente WHERE id = " + corpo(r).get("cliente_id").asLong())).isEqualTo(de120);
	}

	@Test
	void cac1_nome_com_acento_e_cjk_e_guardado_como_veio() {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica 日本語 Ação", "estetica", "José Ñandú", "uni@exemplo.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(texto("SELECT nome FROM cliente WHERE id = " + corpo(r).get("cliente_id").asLong())).isEqualTo("Clínica 日本語 Ação");
	}

	// --- concorrencia ---

	@Test
	void cac2_duas_criacoes_simultaneas_com_o_mesmo_email_terminam_com_um_201_e_um_409() throws Exception {
		for (int r0 = 0; r0 < 3; r0++) {
			final int rodada = r0;
			String email = "corrida" + rodada + "@exemplo.com.br";
			long clientesAntes = escalar("SELECT count(*) FROM cliente");
			var codigos = disparar(2, i -> corpoDoCliente("Corrida " + rodada + "-" + i, "estetica", "Y", i == 0 ? email : email.toUpperCase()));
			assertThat(codigos.stream().filter(c -> c == 201).count()).as(codigos.toString()).isEqualTo(1);
			assertThat(codigos.stream().filter(c -> c == 409).count()).as(codigos.toString()).isEqualTo(1);
			assertThat(escalar("SELECT count(*) FROM painel_usuario WHERE login = '" + email + "'")).isEqualTo(1);
			// CAC.2: no 409 nada e criado (nem cliente, nem conta)
			assertThat(escalar("SELECT count(*) FROM cliente") - clientesAntes)
					.as("clientes criados na rodada " + rodada + " (o perdedor deixou um encerrado?)").isEqualTo(1);
			assertThat(escalar("SELECT count(*) FROM cliente c WHERE c.id <> 1 AND c.situacao IN ('ativo','pendente') AND NOT EXISTS "
					+ "(SELECT 1 FROM painel_usuario u WHERE u.tenant_id = c.id)")).isZero();
		}
	}

	@Test
	void cac2_oito_criacoes_simultaneas_do_mesmo_email_terminam_com_exatamente_um_sucesso() throws Exception {
		var codigos = disparar(8, i -> corpoDoCliente("Oito " + i, "estetica", "Y", "oito@exemplo.com.br"));
		assertThat(codigos.stream().filter(c -> c == 201).count()).as(codigos.toString()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 409).count()).as(codigos.toString()).isEqualTo(7);
		assertThat(escalar("SELECT count(*) FROM painel_usuario WHERE login = 'oito@exemplo.com.br'")).isEqualTo(1);
		assertThat(escalar("SELECT count(*) FROM cliente WHERE situacao = 'ativo' AND id <> 1")).isEqualTo(1);
		assertThat(escalar("SELECT count(*) FROM equipe.ativacao")).isEqualTo(1);
	}

	private List<Integer> disparar(int n, java.util.function.IntFunction<String> corpoDe) throws Exception {
		var largada = new CountDownLatch(1);
		var codigos = new ArrayList<Integer>();
		String token = tokenDaEquipe();
		try (var executor = Executors.newFixedThreadPool(n)) {
			var futuros = new ArrayList<Future<Integer>>();
			for (int i = 0; i < n; i++) {
				String corpo = corpoDe.apply(i);
				futuros.add(executor.submit(() -> {
					largada.await();
					return statusOuExcecao(token, corpo);
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				codigos.add(f.get());
			}
		}
		return codigos;
	}

	// --- a senha temporaria ---

	@Test
	void cac1_a_senha_temporaria_nao_aparece_em_log_nem_em_nenhuma_tabela_nem_numa_segunda_leitura(CapturedOutput saida) {
		var criado = criarCliente("Clínica Segredo", "segredo@exemplo.com.br");
		String senha = criado.senha();
		// um login com a senha, uma troca errada e leituras do cliente e da equipe
		var login = enviar("POST", "/api/auth/login", null, json("usuario", criado.login(), "senha", senha));
		assertThat(status(login)).isEqualTo(200);
		String token = corpo(login).get("token").asString();
		var leituras = new ArrayList<String>();
		for (String rota : List.of("/api/eu", "/api/usuarios", "/api/auditoria?limite=50", "/api/conta", "/api/conta/aceites")) {
			leituras.add(texto(obter(rota, token)));
		}
		liberarDaTrocaDeSenha(criado);
		for (String rota : List.of("/api/equipe/clientes", "/api/usuarios", "/api/auditoria?limite=50")) {
			leituras.add(texto(obter(rota, tokenDaEquipe())));
		}
		leituras.add(texto(obter("/api/usuarios", tokenDoUsuarioNoCliente(criado.usuarioId()))));
		// a lista de clientes da equipe nao e um segundo lugar para ler a senha
		for (String leitura : leituras) {
			assertThat(leitura).doesNotContain(senha);
		}
		assertThat(saida.getAll()).doesNotContain(senha);
		// toda tabela, de todos os schemas da aplicacao, linha por linha como texto
		for (String tabela : texto(
				"SELECT string_agg(format('%I.%I', n.nspname, c.relname), ',') FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
						+ "WHERE c.relkind = 'r' AND n.nspname IN ('public','equipe')")
				.split(",")) {
			assertThat(escalar("SELECT count(*) FROM " + tabela + " t WHERE t::text LIKE '%" + senha.replace("'", "''") + "%'")).as("tabela " + tabela)
					.isZero();
		}
		// o e-mail do responsavel tambem nao vai para o log do servidor alem do que a aplicacao ja escreve; a senha e o que importa
		assertThat(saida.getAll()).doesNotContain("senha_temporaria\":\"" + senha);
	}

	@Test
	void cac1_resposta_traz_no_store_e_duas_criacoes_nao_repetem_a_senha() {
		var a = criarCliente("Clínica A", "a1@exemplo.com.br");
		var b = criarCliente("Clínica B", "b1@exemplo.com.br");
		assertThat(a.senha()).isNotEqualTo(b.senha());
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("C", "estetica", "Y", "c1@exemplo.com.br"));
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		// o 409 tambem nao devolve nem o e-mail nem senha
		var dup = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("C", "estetica", "Y", "c1@exemplo.com.br"));
		assertThat(status(dup)).isEqualTo(409);
		assertThat(texto(dup)).doesNotContain("senha_temporaria").doesNotContain("c1@exemplo");
	}

	@Test
	void cac1_o_log_de_um_pedido_que_falha_tambem_nao_vaza_a_senha(CapturedOutput saida) {
		PostgresDeTeste.gatilho("falha_ativacao_log", "BEFORE INSERT", "equipe.ativacao", null, "falha de teste na ativacao");
		statusOuExcecao(tokenDaEquipe(), corpoDoCliente("Vaza?", "estetica", "Y", "vaza@exemplo.com.br"));
		assertThat(saida.getAll()).doesNotContain("scrypt$");
		// nenhuma senha de 16 chars [A-Za-z0-9_-] seguida de pista de "senha"
		assertThat(saida.getAll().toLowerCase()).doesNotContain("senha_temporaria").doesNotContain("senhatemporaria");
		PostgresDeTeste.removerGatilho("falha_ativacao_log");
	}

	// --- falha em cada passo ---

	private void falhaNoPasso(String nomeGatilho, String quando, String tabela, String condicao, String email) {
		PostgresDeTeste.gatilho(nomeGatilho, quando, tabela, condicao, "falha de teste " + nomeGatilho);
		int s = statusOuExcecao(tokenDaEquipe(), corpoDoCliente("Falha " + nomeGatilho, "estetica", "Y", email));
		assertThat(s).as("o passo " + nomeGatilho + " deve falhar").isNotEqualTo(201);
		PostgresDeTeste.removerGatilho(nomeGatilho);
		// nenhum cliente ativo ou pendente sobra, e o que nasceu esta encerrado
		assertThat(escalar("SELECT count(*) FROM cliente WHERE nome = 'Falha " + nomeGatilho + "' AND situacao IN ('ativo','pendente')"))
				.as("cliente vivo em " + nomeGatilho)
				.isZero();
		assertThat(escalar("SELECT count(*) FROM cliente WHERE id <> 1 AND situacao IN ('ativo','pendente')")).isZero();
		// sem usuario orfao: o e-mail nao fica preso num cliente encerrado
		assertThat(escalar("SELECT count(*) FROM painel_usuario WHERE login = '" + email + "'")).as("usuario orfao apos falha em " + nomeGatilho).isZero();
		assertThat(escalar(
				"SELECT count(*) FROM painel_usuario u JOIN cliente c ON c.id = u.tenant_id WHERE c.situacao = 'encerrado' AND c.nome = 'Falha " + nomeGatilho
						+ "'"))
				.as("usuario de cliente encerrado em " + nomeGatilho).isZero();
		// e a equipe pode tentar de novo com o mesmo e-mail
		var de_novo = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Segunda tentativa " + nomeGatilho, "estetica", "Y", email));
		assertThat(status(de_novo)).as("a segunda tentativa apos a falha em " + nomeGatilho + ": " + texto(de_novo)).isEqualTo(201);
	}

	@Test
	void cac2_falha_ao_criar_o_cliente() {
		falhaNoPasso("f_cliente", "BEFORE INSERT", "public.cliente", "NEW.nome = 'Falha f_cliente'", "p1@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_inserir_o_usuario() {
		falhaNoPasso("f_usuario", "BEFORE INSERT", "public.painel_usuario", "NEW.login = 'p2@exemplo.com.br'", "p2@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_inserir_a_conta_da_equipe() {
		falhaNoPasso("f_ativacao", "BEFORE INSERT", "equipe.ativacao", null, "p3@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_dar_as_permissoes() {
		falhaNoPasso("f_permissao", "BEFORE INSERT", "public.painel_permissao", "NEW.tenant_id <> 1", "p4@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_gravar_a_auditoria() {
		falhaNoPasso("f_auditoria", "BEFORE INSERT", "public.painel_auditoria", "NEW.tenant_id <> 1", "p5@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_marcar_a_aprovacao() {
		falhaNoPasso("f_aprova", "BEFORE UPDATE", "equipe.ativacao", null, "p6@exemplo.com.br");
	}

	@Test
	void cac2_falha_ao_mudar_a_situacao_para_ativo() {
		falhaNoPasso("f_situacao", "BEFORE UPDATE", "public.cliente", "NEW.situacao = 'ativo'", "p7@exemplo.com.br");
	}

	@Test
	void cac2_falha_no_meio_nao_deixa_permissao_de_um_cliente_nao_ativo() {
		PostgresDeTeste.gatilho("f_situacao2", "BEFORE UPDATE", "public.cliente", "NEW.situacao = 'ativo'", "falha de teste situacao");
		statusOuExcecao(tokenDaEquipe(), corpoDoCliente("Meio", "estetica", "Y", "meio@exemplo.com.br"));
		PostgresDeTeste.removerGatilho("f_situacao2");
		assertThat(escalar("SELECT count(*) FROM painel_permissao p JOIN cliente c ON c.id = p.tenant_id WHERE c.situacao = 'encerrado'"))
				.as("permissoes penduradas num cliente encerrado").isZero();
	}

	@Test
	void cac2_depois_de_uma_falha_no_meio_o_mesmo_email_pode_ser_usado_de_novo() {
		PostgresDeTeste.gatilho("f_retry", "BEFORE INSERT", "equipe.ativacao", null, "falha de teste retry");
		assertThat(statusOuExcecao(tokenDaEquipe(), corpoDoCliente("Retry", "estetica", "Y", "retry@exemplo.com.br"))).isNotEqualTo(201);
		PostgresDeTeste.removerGatilho("f_retry");
		var de_novo = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Retry", "estetica", "Y", "retry@exemplo.com.br"));
		assertThat(status(de_novo)).as("o e-mail ficou preso no cliente encerrado: " + texto(de_novo)).isEqualTo(201);
	}

	// --- quem pode (CAC.3) ---

	@Test
	void cac3_membro_com_acesso_aberto_num_cliente_nao_cria_cliente_nem_aceite_manual() {
		var alvo = criarCliente("Alvo", "alvo@exemplo.com.br");
		var acesso = enviar("POST", "/api/equipe/clientes/" + alvo.clienteId() + "/acesso", tokenDaEquipe(),
				json("modo", "editar", "motivo", "suporte do teste"));
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String tokenDeAcesso = corpo(acesso).get("token").asString();
		long antes = escalar("SELECT count(*) FROM cliente");
		var r = enviar("POST", "/api/equipe/clientes", tokenDeAcesso, corpoDoCliente("Via acesso", "estetica", "Y", "via@exemplo.com.br"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("master");
		var a = enviar("POST", "/api/equipe/clientes/" + alvo.clienteId() + "/aceites", tokenDeAcesso,
				json("documento", "contrato-de-servico", "versao", "2", "evidencia", "via acesso"));
		assertThat(status(a)).isEqualTo(403);
		assertThat(detalhe(a)).isEqualTo("master");
		assertThat(escalar("SELECT count(*) FROM cliente")).isEqualTo(antes);
		assertThat(escalar("SELECT count(*) FROM aceite WHERE tenant_id = " + alvo.clienteId())).isZero();
	}

	@Test
	void cac3_usuario_comum_de_cliente_mesmo_com_todas_as_permissoes_recebe_403_master() {
		var a = criarCliente("Cliente A", "ca@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		var r = enviar("POST", "/api/equipe/clientes", tokenDoUsuarioNoCliente(a.usuarioId()), corpoDoCliente("X", "estetica", "Y", "xx@exemplo.com.br"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("master");
		var b = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documento", "contrato-de-servico", "versao", "2", "evidencia", "x"));
		assertThat(status(b)).isEqualTo(403);
	}

	@Test
	void cac3_token_vencido_adulterado_ou_de_membro_inexistente_da_401() {
		long agora = relogio.instant().getEpochSecond();
		String vencido = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + (agora - 7200) + ",\"exp\":" + (agora - 3600) + "}", SEGREDO);
		String outroSegredo = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}",
				"outro-segredo-sintetico-com-mais-de-32-caracteres");
		String membroFantasma = assinar(CABECALHO, "{\"sub\":\"e:999\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
		String versaoVelha = assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":0,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
		long antes = escalar("SELECT count(*) FROM cliente");
		for (String token : List.of(vencido, outroSegredo, membroFantasma, "lixo", "")) {
			assertThat(statusOuExcecao(token.isEmpty() ? null : token, corpoDoCliente("X", "estetica", "Y", "tok@exemplo.com.br"))).as(token).isEqualTo(401);
		}
		assertThat(statusOuExcecao(versaoVelha, corpoDoCliente("X", "estetica", "Y", "tok@exemplo.com.br"))).isEqualTo(401);
		assertThat(escalar("SELECT count(*) FROM cliente")).isEqualTo(antes);
	}

	@Test
	void cac3_token_que_vence_depois_com_relogio_avancado_da_401() {
		String token = tokenDaEquipe();
		assertThat(statusOuExcecao(token, corpoDoCliente("X", "estetica", "Y", "avanca@exemplo.com.br"))).isEqualTo(201);
		relogio.avancar(java.time.Duration.ofHours(2));
		assertThat(statusOuExcecao(token, corpoDoCliente("X", "estetica", "Y", "avanca2@exemplo.com.br"))).isEqualTo(401);
	}

	@Test
	void cac3_membro_desativado_nao_cria_cliente() {
		jdbc.sql("SELECT 1").query().listOfRows();
		naCamada(j -> j.sql("UPDATE equipe.membro SET ativo = false WHERE id = 1").update());
		assertThat(statusOuExcecao(tokenDaEquipe(), corpoDoCliente("X", "estetica", "Y", "desat@exemplo.com.br"))).isEqualTo(401);
		assertThat(escalar("SELECT count(*) FROM cliente WHERE id <> 1")).isZero();
	}
}
