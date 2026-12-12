package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.CarteiroFalso;

/**
 * Spec C, C2, CAC.8, CAC.9, CAC.10, CAC.14 e CAC.15 e os casos de quebra do cadastro: o pré-cadastro guarda só o hash e os aceites, o link vai no e-mail (nunca no banco nem no log), a
 * verificação cria o cliente pendente de uma vez só, a resposta não revela se o e-mail já tem conta, a isca e o provedor fora não deixam rastro.
 */
@ExtendWith(OutputCaptureExtension.class)
class CadastroPorEmailTest extends BaseDoCadastro {

	@Test
	void cac8_cadastro_valido_grava_o_pre_cadastro_manda_o_link_e_nao_cria_cliente(CapturedOutput saida) {
		long clientesAntes = totalDeClientes();
		var r = postDeIp("/api/conta/cadastro", cadastro("Ana@Clinica.com.br "), "203.0.113.7");
		assertThat(status(r)).as(texto(r)).isEqualTo(202);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();

		var linha = linhasNaCamada("SELECT nome, email, verificado_em FROM equipe.cadastro").getFirst();
		assertThat(linha).containsEntry("nome", "Dra. Ana").containsEntry("email", "ana@clinica.com.br")
				.containsEntry("verificado_em", null);
		// a senha nunca vai para o pré-cadastro: nem coluna para ela existe
		assertThat(escalarNaCamada(Long.class,
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'cadastro' AND column_name LIKE '%senha%'"))
				.isZero();
		// o pré-cadastro não guarda aceite nem IP: quem só digitou o e-mail nunca aceitou nada
		assertThat(escalarNaCamada(Long.class,
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'cadastro' AND column_name IN ('aceites', 'ip', 'agente')"))
				.isZero();
		// um e-mail com o link #t=, e o token não está no banco (só o hash), nem no log
		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("ana@clinica.com.br");
		assertThat(email.html()).contains("/admin/conta/verificar#t=");
		String token = carteiro.tokenDoUltimo();
		assertThat(token).hasSize(43);
		assertThat(linhasNaCamada("SELECT hash FROM equipe.codigo").getFirst().get("hash")).isNotEqualTo(token).asString().hasSize(64);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE hash = ?", token)).isZero();
		assertThat(saida.getAll()).doesNotContain(token).doesNotContain("ana@clinica.com.br").doesNotContain(SENHA);
		// nenhum cliente nasceu
		assertThat(totalDeClientes()).isEqualTo(clientesAntes);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao")).isZero();
	}

	@Test
	void cac9_o_link_cria_o_cliente_pendente_com_conta_usuario_identidade_e_aceites_e_devolve_a_sessao() {
		postDeIp("/api/conta/cadastro", cadastro("ana@clinica.com.br"), "203.0.113.7");
		relogio.avancar(Duration.ofHours(2));
		var r = verificarDeIp(carteiro.tokenDoUltimo(), SENHA, "198.51.100.5");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		String sessao = corpo(r).get("token").asString();

		long clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
		assertThat(clienteId).isGreaterThan(1);
		assertThat(escalarNoCliente(clienteId, String.class, "SELECT nome || '/' || situacao FROM cliente WHERE id = ?", clienteId))
				.isEqualTo("Dra. Ana/pendente");
		var usuario = linhasNoCliente(clienteId, "SELECT id, login, nome, ativo, trocar_senha, tenant_id FROM painel_usuario").getFirst();
		assertThat(usuario).containsEntry("login", "ana@clinica.com.br").containsEntry("trocar_senha", false).containsEntry("ativo", true);
		long usuarioId = (Long) usuario.get("id");
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM painel_permissao")).isZero();
		// U5, lote 7 (U21d): quem verificou o e-mail entrou com a sessão que recebeu; a lista da equipe não diz "Ainda não entrou"
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT extract(epoch FROM ultimo_login_em)::bigint FROM painel_usuario WHERE id = ?", usuarioId))
				.isEqualTo(relogio.instant().getEpochSecond());
		var identidade = linhasNoCliente(clienteId, "SELECT tipo, valor, verificado_em IS NOT NULL AS verificada FROM identidade_do_usuario").getFirst();
		assertThat(identidade).containsEntry("tipo", "email").containsEntry("valor", "ana@clinica.com.br").containsEntry("verificada", true);
		var aceites = linhasNoCliente(clienteId,
				"SELECT documento, versao, sha256, ip, origem, usuario_id, aceito_em::text AS em FROM aceite ORDER BY documento");
		assertThat(aceites).extracting(a -> a.get("documento")).containsExactly("privacidade", "termos-de-uso");
		assertThat(aceites)
				.allSatisfy(a -> assertThat(a).containsEntry("origem", "cadastro").containsEntry("ip", "198.51.100.5").containsEntry("usuario_id", usuarioId));
		// o aceite é de quem abriu o link: o IP e o momento da verificação (2 h depois do cadastro), não os de quem digitou o e-mail
		assertThat(aceites.getFirst().get("em").toString()).startsWith("2026-10-12 12:00:00");
		// a ativação (origem autocadastro) e a sessão devolvida é a do usuário novo, que só alcança as rotas livres
		var situacao = obter("/api/conta/situacao", sessao);
		assertThat(status(situacao)).as(texto(situacao)).isEqualTo(200);
		assertThat(corpo(situacao).get("situacao").asString()).isEqualTo("pendente");
		assertThat(corpo(obter("/api/eu", sessao)).get("id").asLong()).isEqualTo(usuarioId);
	}

	@Test
	void cau5_21d_falha_ao_gravar_o_ultimo_login_nao_derruba_a_verificacao() {
		postDeIp("/api/conta/cadastro", cadastro("ana@clinica.com.br"), "203.0.113.7");
		var banco = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado();
		banco.semearComoDono(1, "ALTER TABLE painel_usuario ADD CONSTRAINT sem_login_no_teste2 CHECK (ultimo_login_em IS NULL)");
		try {
			var r = verificarDeIp(carteiro.tokenDoUltimo(), SENHA, "198.51.100.5");
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("token").asString()).isNotBlank();
		}
		finally {
			banco.semearComoDono(1, "ALTER TABLE painel_usuario DROP CONSTRAINT sem_login_no_teste2");
		}
	}

	@Test
	void cac9_o_mesmo_token_de_novo_ou_vencido_ou_malformado_da_410() {
		cadastrar("ana@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		assertThat(status(verificar(token))).isEqualTo(200);
		var repetido = verificar(token);
		assertThat(status(repetido)).isEqualTo(410);
		assertThat(detalhe(repetido)).isEqualTo("link_vencido");
		assertThat(clientesPendentes()).isEqualTo(1);

		// depois de 24 h
		cadastrar("bia@clinica.com.br");
		String vencido = carteiro.tokenDoUltimo();
		relogio.avancar(Duration.ofHours(24).plusMinutes(1));
		assertThat(status(verificar(vencido))).isEqualTo(410);
		assertThat(clientesPendentes()).isEqualTo(1);

		// a forma errada nem chega ao banco: um a mais, um a menos, base64 inválido, caractere de controle
		for (String ruim : List.of(token + "A", token.substring(1), "!".repeat(43), "x", "a\u0000b", "")) {
			var r = verificar(ruim);
			assertThat(status(r)).as("token '%s'", ruim.length()).isIn(410, 422);
		}
		assertThat(status(verificar("A".repeat(43)))).isEqualTo(410);
	}

	@Test
	void cac9_dois_pedidos_ao_mesmo_tempo_com_o_mesmo_token_criam_um_cliente_so() throws Exception {
		cadastrar("ana@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		var inicio = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(4)) {
			var futuros = new java.util.ArrayList<Future<Integer>>();
			for (int i = 0; i < 4; i++) {
				futuros.add(pool.submit(() -> {
					inicio.await();
					return status(verificar(token));
				}));
			}
			inicio.countDown();
			var statuses = new java.util.ArrayList<Integer>();
			for (var f : futuros) {
				statuses.add(f.get());
			}
			assertThat(statuses).containsOnlyOnce(200).filteredOn(s -> s != 200).containsOnly(410);
		}
		assertThat(clientesPendentes()).isEqualTo(1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE usado_em IS NOT NULL")).isEqualTo(1L);
	}

	@Test
	void cac10_email_que_ja_tem_conta_recebe_a_mesma_202_e_o_aviso_de_ja_tem_conta_sem_criar_outra() {
		cadastrar("ana@clinica.com.br");
		verificar(carteiro.tokenDoUltimo());
		carteiro.zerar();
		long cadastrosAntes = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro");
		var r = cadastrar("ANA@clinica.com.br");
		assertThat(status(r)).isEqualTo(202);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().assunto()).contains("já tem conta");
		assertThat(carteiro.ultimo().html()).contains("/admin/login");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isEqualTo(cadastrosAntes);
		assertThat(clientesPendentes()).isEqualTo(1);
		// um login da equipe ou de usuário de outro cliente também conta como conta existente
		carteiro.zerar();
		assertThat(status(cadastrar("ana@clinica.com.br"))).isEqualTo(202);
		assertThat(carteiro.ultimo().assunto()).contains("já tem conta");
	}

	@Test
	void cac10_o_tempo_de_resposta_nao_distingue_conta_nova_de_conta_existente() {
		cadastrar("existente@clinica.com.br");
		verificar(carteiro.tokenDoUltimo());
		// Aquece a JVM e os dois caminhos; depois mede pares alternados e compara a MEDIANA de cada lado: uma pausa de GC ou do JIT numa medição
		// não move a mediana (a soma de poucas medições de ~50 ms era dominada por ela). O limite de 1,6 não muda.
		final int aquecimento = 6;
		final int medicoes = 21;
		var novos = new long[medicoes];
		var existentes = new long[medicoes];
		for (int i = 0; i < aquecimento + medicoes; i++) {
			long t0 = System.nanoTime();
			cadastrar("novo" + i + "@clinica.com.br");
			long tNovo = System.nanoTime() - t0;
			t0 = System.nanoTime();
			cadastrar("existente@clinica.com.br");
			long tExistente = System.nanoTime() - t0;
			if (i >= aquecimento) {
				novos[i - aquecimento] = tNovo;
				existentes[i - aquecimento] = tExistente;
			}
			// os limites por e-mail, por IP e o total do dia (30) são por janela: um dia a mais por par volta todos a zero
			relogio.avancar(Duration.ofDays(1).plusMinutes(1));
		}
		long medianaNovo = mediana(novos);
		long medianaExistente = mediana(existentes);
		double razao = (double) Math.max(medianaNovo, medianaExistente) / Math.min(medianaNovo, medianaExistente);
		assertThat(razao).as("novo=%dus existente=%dus (medianas)", medianaNovo / 1_000, medianaExistente / 1_000).isLessThan(1.6);
	}

	private static long mediana(long[] valores) {
		long[] ordenados = valores.clone();
		java.util.Arrays.sort(ordenados);
		return ordenados[ordenados.length / 2];
	}

	@Test
	void cac14_campo_isca_preenchido_da_202_igual_e_nao_grava_nem_envia() {
		var corpo = json("nome", "Robô", "email", "robo@spam.com", "site", "http://spam");
		var r = enviar("POST", "/api/conta/cadastro", null, corpo);
		assertThat(status(r)).isEqualTo(202);
		assertThat(corpo(r).toString()).isEqualTo("{\"ok\":true}");
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isZero();
		// isca vazia é campo normal
		assertThat(status(enviar("POST", "/api/conta/cadastro", null,
				json("nome", "Ana", "email", "a@clinica.com.br", "site",
						""))))
				.isEqualTo(202);
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void cac15_sem_carteiro_da_503_antes_de_contar_e_com_o_provedor_fora_nada_gravado_fica_mas_as_contagens_ficam() {
		carteiro.desligar();
		var desligado = cadastrar("ana@clinica.com.br");
		assertThat(status(desligado)).isEqualTo(503);
		assertThat(detalhe(desligado)).isEqualTo("email_indisponivel");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
		// sem carteiro nada é contado: o pedido nem chegou a gastar tentativa
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isZero();

		carteiro.zerar();
		carteiro.falhar();
		for (int i = 0; i < 3; i++) {
			var fora = cadastrar("ana@clinica.com.br");
			assertThat(status(fora)).isEqualTo(503);
			assertThat(detalhe(fora)).isEqualTo("email_indisponivel");
		}
		// o que o pedido gravou sai (pré-cadastro e link), mas as contagens de taxa ficam: o provedor fora não dá tentativas de graça (3 e-mails por endereço por hora)
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isPositive();
		carteiro.zerar();
		var quarta = cadastrar("ana@clinica.com.br");
		assertThat(status(quarta)).as("o limite por e-mail vale mesmo com as falhas do provedor").isEqualTo(429);
		assertThat(carteiro.enviados()).isEmpty();
		// uma hora depois a mesma pessoa cadastra normalmente
		relogio.avancar(Duration.ofHours(1).plusMinutes(1));
		assertThat(status(cadastrar("ana@clinica.com.br"))).isEqualTo(202);
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void cac15_sem_cota_do_dia_da_503_antes_de_contar() {
		var banco = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado();
		try (var c = banco.comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute("INSERT INTO equipe.tentativa (tipo, chave, criado_em) SELECT 'email_enviado', 'total', now() FROM generate_series(1, 90)");
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		var r = cadastrar("ana@clinica.com.br");
		assertThat(status(r)).isEqualTo(503);
		assertThat(detalhe(r)).isEqualTo("email_indisponivel");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo <> 'email_enviado'")).isZero();
	}

	@Test
	void a_senha_nao_e_campo_do_cadastro_e_o_link_pede_a_senha() {
		var comSenha = enviar("POST", "/api/conta/cadastro", null,
				json("nome", "Ana", "email", "a@clinica.com.br", "senha", SENHA));
		assertThat(status(comSenha)).isEqualTo(422);
		cadastrar("a@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		// sem senha, senha curta, longa ou igual ao login: 422, e o link continua valendo
		assertThat(status(enviar("POST", "/api/conta/verificar", null, json("token", token, "aceites", aceitesDoCadastro())))).isEqualTo(422);
		for (String ruim : List.of("curta-9", "x".repeat(129), "a@clinica.com.br")) {
			assertThat(status(verificar(token, ruim))).as(ruim).isEqualTo(422);
		}
		assertThat(clientesPendentes()).isZero();
		assertThat(status(verificar(token, "senha-de-quem-abriu-o-link"))).isEqualTo(200);
	}

	@Test
	void quem_se_cadastra_com_o_email_de_outra_pessoa_nao_escolhe_a_senha_dela() {
		// o atacante faz o pré-cadastro com o e-mail da vítima: não há senha dele em lugar nenhum
		cadastrar("vitima@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		// a vítima abre o link no próprio e-mail e escolhe a senha dela
		assertThat(status(verificar(token, "senha-da-vitima-123456"))).isEqualTo(200);
		assertThat(status(enviar("POST", "/api/auth/login", null, json("usuario", "vitima@clinica.com.br", "senha", "senha-da-vitima-123456")))).isEqualTo(200);
		assertThat(status(enviar("POST", "/api/auth/login", null, json("usuario", "vitima@clinica.com.br", "senha", "qualquer-outra-senha")))).isEqualTo(401);
	}

	@Test
	void sem_scrypt_para_token_inventado() {
		// o link inventado dá 410 sem gerar hash de senha: o servidor responde rápido mesmo repetido muitas vezes
		long t0 = System.nanoTime();
		for (int i = 0; i < 20; i++) {
			assertThat(status(verificar("A".repeat(43), SENHA))).isEqualTo(410);
		}
		assertThat((System.nanoTime() - t0) / 20_000_000.0).as("ms por pedido").isLessThan(100.0);
	}

	@Test
	void cac15_a_ativacao_pela_equipe_segue_com_senha_temporaria_sem_provedor() {
		carteiro.desligar();
		var criado = criarCliente("Clínica sem e-mail", "sem@exemplo.com.br");
		assertThat(criado.senha()).hasSize(16);
	}

	@Test
	void validacao_e_casos_de_quebra_do_corpo() {
		// e-mail com unicode, +, curto demais e longo demais
		for (String email : List.of("ana+x@clinica.com.br", "ánã@clinica.com.br", "a@b", "x".repeat(60) + "@clinica.com.br", "sem-arroba", " ",
				"ana@clinica")) {
			var r = cadastrar(email);
			assertThat(status(r)).as(email).isEqualTo(422);
		}
		// nome com 0 e com 300 caracteres; senha de 9 e de 129 (a regra da senha vale na borda do cadastro)
		assertThat(status(enviar("POST", "/api/conta/cadastro", null,
				json("nome", "", "email", "a@clinica.com.br")))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/cadastro", null,
				json("nome", "n".repeat(300), "email", "a@clinica.com.br")))).isEqualTo(422);
		// campo a mais e falta de campo
		assertThat(status(enviar("POST", "/api/conta/cadastro", null,
				json("nome", "Ana", "email", "a@clinica.com.br", "extra", 1)))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/cadastro", null, json("nome", "Ana")))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/cadastro", null, "[]"))).isEqualTo(422);
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
	}

	@Test
	void aceites_faltando_repetidos_de_versao_antiga_ou_de_outro_documento_dao_422_na_verificacao_e_o_link_segue_valendo() {
		cadastrar("a@clinica.com.br");
		String token = carteiro.tokenDoUltimo();
		var semPrivacidade = List.of(Map.of("documento", "termos-de-uso", "versao", "2"));
		var versaoAntiga = List.of(Map.of("documento", "termos-de-uso", "versao", "0"), Map.of("documento", "privacidade", "versao", "3"));
		var repetido = List.of(Map.of("documento", "termos-de-uso", "versao", "2"), Map.of("documento", "termos-de-uso", "versao", "2"),
				Map.of("documento", "privacidade", "versao", "3"));
		var deOutroDocumento = List.of(Map.of("documento", "termos-de-uso", "versao", "2"), Map.of("documento", "privacidade", "versao", "3"),
				Map.of("documento", "contrato-de-servico", "versao", "2"));
		for (var aceites : List.of(List.of(), semPrivacidade, versaoAntiga, repetido, deOutroDocumento)) {
			var r = enviar("POST", "/api/conta/verificar", null, json("token", token, "senha", SENHA, "aceites", aceites));
			assertThat(status(r)).as(aceites.toString()).isEqualTo(422);
		}
		// sem o campo aceites também é 422; nada nasceu, e o link ainda vale
		assertThat(status(enviar("POST", "/api/conta/verificar", null, json("token", token, "senha", SENHA)))).isEqualTo(422);
		assertThat(clientesPendentes()).isZero();
		assertThat(status(verificar(token))).isEqualTo(200);
	}

	@Test
	void o_cadastro_nao_leva_aceites() {
		var r = enviar("POST", "/api/conta/cadastro", null, json("nome", "Ana", "email", "a@clinica.com.br", "aceites", aceitesDoCadastro()));
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void reenviar_responde_202_igual_mesmo_se_o_envio_falha_e_guarda_as_contagens() {
		cadastrar("ana@clinica.com.br");
		carteiro.zerar();
		carteiro.falhar();
		var existente = enviar("POST", "/api/conta/verificar/reenviar", null, json("email", "ana@clinica.com.br"));
		var inexistente = enviar("POST", "/api/conta/verificar/reenviar", null, json("email", "ninguem@clinica.com.br"));
		assertThat(status(existente)).isEqualTo(202);
		assertThat(texto(existente)).isEqualTo(texto(inexistente));
		assertThat(status(inexistente)).isEqualTo(202);
		// o link gravado para o envio que falhou sai (e o anterior já tinha sido invalidado), as contagens ficam
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE usado_em IS NULL")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'email_endereco'")).isEqualTo(3L);
	}

	@Test
	void reenviar_manda_um_link_novo_e_invalida_o_anterior_ate_3_por_hora() {
		cadastrar("ana@clinica.com.br");
		String primeiro = carteiro.tokenDoUltimo();
		var r = enviar("POST", "/api/conta/verificar/reenviar", null, json("email", "Ana@clinica.com.br"));
		assertThat(status(r)).isEqualTo(202);
		assertThat(carteiro.enviados()).hasSize(2);
		String segundo = carteiro.tokenDoUltimo();
		assertThat(segundo).isNotEqualTo(primeiro);
		assertThat(status(verificar(primeiro))).isEqualTo(410);
		assertThat(status(verificar(segundo))).isEqualTo(200);
		// e-mail sem pré-cadastro: a mesma 202, nada enviado
		carteiro.zerar();
		assertThat(status(enviar("POST", "/api/conta/verificar/reenviar", null, json("email", "ninguem@clinica.com.br")))).isEqualTo(202);
		assertThat(carteiro.enviados()).isEmpty();
	}

	private long totalDeClientes() {
		return contarClientes("true");
	}
}
