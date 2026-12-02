package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec C, C3, D10, D11, D19 e D20, CAC.18, CAC.19 e CAC.20: a fila da equipe lista só os clientes pendentes, do mais antigo ao mais novo, com o resumo, a marca de enviado, os aceites e
 * o ritmo da semana; aprovar libera o cliente (D13), copia a razão social e o documento para a conta e manda "conta ativada"; recusar encerra, guarda o motivo só na equipe e manda um
 * e-mail neutro; aprovar e recusar ao mesmo tempo, uma ganha; o expurgo apaga o formulário e o usuário do recusado em 90 dias e mantém os aceites.
 */
@ExtendWith(OutputCaptureExtension.class)
class FilaDeAprovacaoTest extends BaseDaAtivacao {

	/** A D13 (com o nível que o catálogo permite: {@code atendimento_fila} só tem {@code ver}). */
	private static final Map<String, String> GRADE_DA_D13 = comAgenda(
			Map.of("numeros", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar",
					"atendimento_envio", "editar", "atendimento_fila", "ver", "cliente_config", "editar", "atendimento_bloqueios",
					"editar", "atendimento_exclusao", "editar", "cliente_relatorio", "editar", "cliente_equipe", "editar"));

	/** A AG3 (DAG3.1) acrescenta a função agenda ao padrão do responsável. */
	private static Map<String, String> comAgenda(Map<String, String> grade) {
		var todas = new java.util.HashMap<>(grade);
		todas.put("agenda", "editar");
		return Map.copyOf(todas);
	}

	@Autowired
	private List<ParteDoExpurgo> partes;

	@Test
	void cac18_a_fila_lista_so_os_pendentes_do_mais_antigo_ao_mais_novo_com_o_resumo() {
		var velho = novoPendente("velho@clinica.com.br");
		var novo = novoPendente("novo@clinica.com.br");
		var meio = novoPendente("meio@clinica.com.br");
		preencherEEnviar(novo, "Clínica Nova");
		// o do meio preenche pouco e diz que atende menos de 10 por dia
		assertThat(status(salvarRascunho(meio, Map.of("nome_da_clinica", "Clínica Meio", "conversas_por_dia", "menos_de_10")))).isEqualTo(200);
		// um cliente ativo criado pela equipe não entra
		criarCliente("Clínica Ativa", "ativa@exemplo.com.br");

		var r = obter("/api/equipe/cadastros", tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.propertyNames()).containsExactly("aprovados_na_semana", "cadastros");
		assertThat(corpo.get("aprovados_na_semana").asInt()).isZero();
		var cadastros = corpo.get("cadastros");
		assertThat(cadastros).hasSize(3);
		assertThat(cadastros.get(0).get("id").asLong()).as("do mais antigo ao mais novo").isEqualTo(velho.clienteId());
		assertThat(cadastros.get(1).get("id").asLong()).isEqualTo(novo.clienteId());
		assertThat(cadastros.get(2).get("id").asLong()).isEqualTo(meio.clienteId());
		for (var c : cadastros) {
			assertThat(c.get("situacao").asString()).isEqualTo("pendente");
			assertThat(c.get("origem").asString()).isEqualTo("autocadastro");
		}
		var doVelho = cadastros.get(0);
		assertThat(doVelho.get("formulario").get("estado").asString()).isEqualTo("nenhum");
		assertThat(doVelho.get("formulario").get("enviado_em").isNull()).isTrue();
		assertThat(doVelho.get("responsavel").get("email").asString()).isEqualTo("velho@clinica.com.br");
		assertThat(doVelho.get("aceites_em_dia").asBoolean()).isFalse();
		var doNovo = cadastros.get(1);
		assertThat(doNovo.get("formulario").get("estado").asString()).isEqualTo("enviado");
		assertThat(doNovo.get("formulario").get("enviado_em").asString()).isNotBlank();
		assertThat(doNovo.get("formulario").get("resumo").get("nome_da_clinica").asString()).isEqualTo("Clínica Nova");
		assertThat(doNovo.get("formulario").get("resumo").get("cidade").asString()).isEqualTo("Cidade de Teste");
		assertThat(doNovo.get("formulario").get("resumo").get("conversas_por_dia").asString()).isEqualTo("10_a_30");
		assertThat(doNovo.get("aceites_em_dia").asBoolean()).as("os seis documentos vigentes aceitos").isTrue();
		assertThat(doNovo.get("abaixo_do_criterio").asBoolean()).isFalse();
		var doMeio = cadastros.get(2);
		assertThat(doMeio.get("formulario").get("estado").asString()).isEqualTo("rascunho");
		assertThat(doMeio.get("abaixo_do_criterio").asBoolean()).as("o critério só avisa").isTrue();
	}

	@Test
	void cac18_usuario_do_painel_e_sessao_de_acesso_recebem_403_master_em_todas_as_rotas() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var acesso = enviar("POST", "/api/equipe/clientes/" + p.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "ver", "motivo", "suporte do teste"));
		assertThat(status(acesso)).isEqualTo(201);
		String tokenDeAcesso = corpo(acesso).get("token").asString();
		// o usuário de um cliente ativo (o do painel de hoje), o de um cliente pendente e a sessão de acesso da equipe
		var ativo = criarCliente("Clínica Ativa", "ativa@exemplo.com.br");
		liberarDaTrocaDeSenha(ativo);
		String tokenDoAtivo = tokenDoUsuarioNoCliente(ativo.usuarioId());
		assertThat(detalhe(obter("/api/equipe/cadastros", tokenDoAtivo))).isEqualTo("master");
		assertThat(detalhe(obter("/api/equipe/cadastros", tokenDeAcesso))).isEqualTo("master");
		for (String token : List.of(tokenDoAtivo, p.sessao(), tokenDeAcesso)) {
			var base = "/api/equipe/cadastros";
			assertThat(status(obter(base, token))).isEqualTo(403);
			assertThat(status(obter(base + "/" + p.clienteId(), token))).isEqualTo(403);
			assertThat(status(enviar("POST", base + "/" + p.clienteId() + "/aprovar", token, json("plano", PLANO_DA_APROVACAO)))).isEqualTo(403);
			assertThat(status(enviar("POST", base + "/" + p.clienteId() + "/recusar", token, json("motivo", "sem motivo")))).isEqualTo(403);
		}
		assertThat(status(obter("/api/equipe/cadastros", null))).isEqualTo(401);
		// nada mudou
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
	}

	@Test
	void a_ficha_traz_o_formulario_inteiro_e_os_aceites_e_da_404_para_quem_nao_tem_ativacao() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var r = obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var ficha = corpo(r);
		assertThat(ficha.get("id").asLong()).isEqualTo(p.clienteId());
		assertThat(ficha.get("respostas").get("razao_social").asString()).isEqualTo("Clínica Aurora Estética Ltda");
		assertThat(ficha.get("respostas").get("documento").asString()).isEqualTo("11222333000181");
		assertThat(ficha.get("respostas").get("whatsapp").asString()).isEqualTo("5511912345678");
		assertThat(ficha.get("aceites")).hasSize(6);
		assertThat(ficha.get("aceites_em_dia").asBoolean()).isTrue();
		assertThat(ficha.get("aprovados_na_semana").asInt()).isZero();
		assertThat(ficha.get("motivo_da_recusa").isNull()).isTrue();
		// spec I, I4: sem número ainda, a base da IA não está preenchida
		assertThat(ficha.get("base_da_ia_preenchida").asBoolean()).isFalse();

		assertThat(status(obter("/api/equipe/cadastros/999999", tokenDaEquipe()))).isEqualTo(404);
		assertThat(status(obter("/api/equipe/cadastros/1", tokenDaEquipe()))).as("o cliente da instalação não tem ativação").isEqualTo(404);
		assertThat(status(obter("/api/equipe/cadastros/abc", tokenDaEquipe()))).isEqualTo(422);
		assertThat(status(obter("/api/equipe/cadastros/0", tokenDaEquipe()))).isEqualTo(422);
	}

	@Test
	void cac19_aprovar_libera_o_cliente_copia_a_conta_audita_e_manda_conta_ativada() {
		var p = novoPendente("ana@clinica.com.br");
		// antes do formulário enviado não aprova
		var cedo = aprovar(p.clienteId());
		assertThat(status(cedo)).isEqualTo(409);
		assertThat(detalhe(cedo)).isEqualTo("formulario_nao_enviado");
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
		preencherEEnviar(p, "Clínica Aurora");
		carteiro.zerar();

		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(corpo(r).get("email_enviado").asBoolean()).isTrue();

		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		// as permissões da D13, só do responsável
		var grade = new LinkedHashMap<String, String>();
		linhasNoCliente(p.clienteId(), "SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = ?", p.usuarioId())
				.forEach(l -> grade.put((String) l.get("funcao"), (String) l.get("nivel")));
		assertThat(grade).isEqualTo(GRADE_DA_D13);
		// quem aprovou e quando; a conta de cobrança com a razão social e o documento do formulário
		var ativacao = linhasNaCamada("SELECT aprovado_por, aprovado_em IS NOT NULL AS aprovado, recusado_em FROM equipe.ativacao WHERE cliente_id = ?",
				p.clienteId())
				.getFirst();
		assertThat(ativacao).containsEntry("aprovado_por", 1L).containsEntry("aprovado", true).containsEntry("recusado_em", null);
		var conta = linhasNaCamada("SELECT razao_social, documento, email_cobranca FROM equipe.conta WHERE cliente_id = ?", p.clienteId()).getFirst();
		assertThat(conta).containsEntry("razao_social", "Clínica Aurora Estética Ltda").containsEntry("documento", "11222333000181")
				.containsEntry("email_cobranca", "ana@clinica.com.br");
		// a auditoria do cliente tem a linha da aprovação, feita pela equipe
		var auditoria = linhasNoCliente(p.clienteId(), "SELECT login, metodo, alvo::text AS alvo FROM painel_auditoria WHERE login LIKE 'equipe:%'");
		// duas linhas da equipe: a aprovação e (spec B) a assinatura em teste criada junto
		assertThat(auditoria).hasSize(2);
		assertThat(auditoria).allSatisfy(l -> assertThat(l).containsEntry("login", "equipe:dono"));
		assertThat(auditoria.stream().map(l -> (String) l.get("alvo")).toList()).anyMatch(a -> a.contains("\"cliente_id\": " + p.clienteId()))
				.anyMatch(a -> a.contains("assinatura_id"));
		// "conta ativada" para o responsável, com o link do painel
		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("ana@clinica.com.br");
		assertThat(email.assunto()).contains("ativada");
		assertThat(email.html()).contains("/admin/login");
		// o usuário agora alcança as rotas dele
		assertThat(status(obter("/api/numeros", p.sessao()))).isEqualTo(200);
		assertThat(corpo(obter("/api/conta/situacao", p.sessao())).get("situacao").asString()).isEqualTo("ativo");

		// aprovar de novo, ou recusar depois: 409, e nada muda
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(409);
		assertThat(status(recusar(p.clienteId(), "tarde demais"))).isEqualTo(409);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_permissao")).isEqualTo((long) GRADE_DA_D13.size());
		// e ele sai da fila
		assertThat(corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("cadastros")).isEmpty();
		assertThat(corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("aprovados_na_semana").asInt()).isEqualTo(1);
	}

	@Test
	void cac19_aprovar_o_sexto_da_semana_funciona_e_a_fila_so_avisa() {
		for (int i = 1; i <= 6; i++) {
			var p = novoPendente("cliente" + i + "@clinica.com.br");
			preencherEEnviar(p, "Clínica " + i);
			var r = aprovar(p.clienteId());
			assertThat(status(r)).as("aprovação " + i + ": " + texto(r)).isEqualTo(200);
		}
		var sete = novoPendente("cliente7@clinica.com.br");
		preencherEEnviar(sete, "Clínica 7");
		var fila = corpo(obter("/api/equipe/cadastros", tokenDaEquipe()));
		assertThat(fila.get("aprovados_na_semana").asInt()).isEqualTo(6);
		// o aviso à equipe do formulário seguinte já diz o ritmo
		var avisos = carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test")).toList();
		assertThat(avisos.getLast().texto()).contains("6 aprovado(s) nos últimos 7 dias");
		// passada a semana, o ritmo zera
		relogio.avancar(Duration.ofDays(8));
		assertThat(corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("aprovados_na_semana").asInt()).isZero();
	}

	@Test
	void cac20_recusar_encerra_guarda_o_motivo_so_na_equipe_e_manda_e_mail_neutro(CapturedOutput saida) {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		carteiro.zerar();
		String motivo = "Fora do perfil: segredo-interno-123";

		// motivo curto, ausente ou longo demais
		assertThat(status(recusar(p.clienteId(), "ab"))).isEqualTo(422);
		assertThat(status(recusar(p.clienteId(), "x".repeat(501)))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/equipe/cadastros/" + p.clienteId() + "/recusar", tokenDaEquipe(), "{}"))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/equipe/cadastros/" + p.clienteId() + "/recusar", tokenDaEquipe(), "{\"motivo\": \"abcd\", \"x\": 1}")))
				.isEqualTo(422);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");

		var r = recusar(p.clienteId(), motivo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("email_enviado").asBoolean()).isTrue();
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("encerrado");
		var ativacao = linhasNaCamada("SELECT motivo_recusa, recusado_em IS NOT NULL AS recusado, aprovado_em FROM equipe.ativacao WHERE cliente_id = ?",
				p.clienteId())
				.getFirst();
		assertThat(ativacao).containsEntry("motivo_recusa", motivo).containsEntry("recusado", true).containsEntry("aprovado_em", null);
		// o motivo não está no e-mail, na auditoria do cliente, nem em log
		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("ana@clinica.com.br");
		assertThat(email.html() + email.texto() + email.assunto()).doesNotContain("segredo-interno").contains("Não conseguimos ativar");
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE alvo::text LIKE '%segredo-interno%'")).isZero();
		assertThat(saida.getAll()).doesNotContain("segredo-interno");
		// a auditoria do cliente registra a recusa pela equipe
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE login = 'equipe:dono'")).isEqualTo(1L);
		// o motivo só aparece para a equipe, na ficha
		assertThat(corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe())).get("motivo_da_recusa").asString()).isEqualTo(motivo);
		assertThat(corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe())).get("situacao").asString()).isEqualTo("encerrado");

		// o login do usuário passa a dar o 401 de hoje (cliente encerrado, F4 D14)
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "ana@clinica.com.br", "senha", SENHA));
		assertThat(status(login)).isEqualTo(401);
		// recusar de novo e aprovar depois: 409
		assertThat(status(recusar(p.clienteId(), "de novo"))).isEqualTo(409);
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(409);
		assertThat(corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("cadastros")).isEmpty();
	}

	@Test
	void aprovar_com_razao_social_ou_documento_vazios_da_409_e_nada_muda() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		// um formulário enviado sem razão social (só possível por SQL: o envio exige os campos)
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(),
				"UPDATE formulario_de_ativacao SET respostas = respostas - 'razao_social'");
		var r = aprovar(p.clienteId());
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("formulario_incompleto");
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.conta WHERE cliente_id = ?", p.clienteId())).isZero();
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(),
				"UPDATE formulario_de_ativacao SET respostas = jsonb_set(respostas, '{razao_social}', '\"X\"') - 'documento'");
		assertThat(detalhe(aprovar(p.clienteId()))).isEqualTo("formulario_incompleto");
	}

	@Test
	void a_fila_filtra_por_situacao_antes_do_limite() {
		// ativações sem decisão cujo cliente não é pendente (ativado por SQL) não ocupam lugar na fila
		var p = novoPendente("ana@clinica.com.br");
		var q = novoPendente("bia@clinica.com.br");
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(), "UPDATE cliente SET situacao = 'ativo'");
		var fila = corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("cadastros");
		assertThat(fila).hasSize(1);
		assertThat(fila.get(0).get("id").asLong()).isEqualTo(q.clienteId());
	}

	@Test
	void recusar_sem_formulario_enviado_tambem_vale() {
		var p = novoPendente("ana@clinica.com.br");
		assertThat(status(recusar(p.clienteId(), "spam"))).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("encerrado");
		assertThat(status(recusar(999999, "nada"))).isEqualTo(404);
		assertThat(status(aprovar(999999))).isEqualTo(404);
		assertThat(status(recusar(1, "instalação"))).isEqualTo(404);
	}

	@Test
	void aprovar_e_recusar_ao_mesmo_tempo_uma_ganha_e_a_outra_da_409() throws Exception {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var largada = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			Future<Integer> aprovando = pool.submit(() -> {
				largada.await();
				return status(aprovar(p.clienteId()));
			});
			Future<Integer> recusando = pool.submit(() -> {
				largada.await();
				return status(recusar(p.clienteId(), "ao mesmo tempo"));
			});
			largada.countDown();
			var resultados = List.of(aprovando.get(), recusando.get());
			assertThat(resultados).containsExactlyInAnyOrder(200, 409);
			String situacao = escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente");
			assertThat(situacao).isEqualTo(aprovando.get() == 200 ? "ativo" : "encerrado");
		}
		// uma decisão só na equipe: ou aprovou ou recusou
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = ? AND (aprovado_em IS NULL) = (recusado_em IS NULL)",
				p.clienteId()))
				.isZero();
	}

	@Test
	void d19_90_dias_depois_o_expurgo_apaga_formulario_e_usuario_do_recusado_e_guarda_os_aceites() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var aprovado = novoPendente("bia@clinica.com.br");
		preencherEEnviar(aprovado, "Clínica Bia");
		assertThat(status(aprovar(aprovado.clienteId()))).isEqualTo(200);
		assertThat(status(recusar(p.clienteId(), "perfil"))).isEqualTo(200);
		// a auditoria de uma ação da própria pessoa (login = e-mail dela) e a da equipe sobre o cliente
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(),
				"INSERT INTO painel_auditoria (tenant_id, usuario_id, login, metodo, rota, status, criado_em) VALUES (" + p.clienteId() + ", " + p.usuarioId()
						+ ", 'ana@clinica.com.br', 'PUT', '/api/conta/ativacao', 200, now())");
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).as("antes do prazo o nome fica").isEqualTo("Dra. Ana");
		var parte = partes.stream().filter(x -> x.mensagemDeFalha().contains("recusados")).findFirst().orElseThrow();
		assertThat(parte.daCamada()).isTrue();

		relogio.avancar(Duration.ofDays(89));
		ForaDoContexto.chamar(() -> parte.expurgar());
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).as("antes dos 90 dias nada some").isEqualTo(1L);
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_usuario")).isEqualTo(1L);

		relogio.avancar(Duration.ofDays(2));
		var mensagem = ForaDoContexto.chamar(() -> parte.expurgar());
		assertThat(mensagem).isPresent();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_usuario")).isZero();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM identidade_do_usuario")).isZero();
		// o nome do cliente (o da pessoa) e o e-mail dela na auditoria saem; a ação da equipe na auditoria fica
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("cliente encerrado #" + p.clienteId());
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE login LIKE '%ana@clinica%'")).isZero();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE usuario_id = ?", p.usuarioId())).isGreaterThan(0);
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE usuario_id = ? AND login <> ?", p.usuarioId(),
				"usuario_expurgado:" + p.usuarioId())).isZero();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM painel_auditoria WHERE login = 'equipe:dono'")).isEqualTo(1L);
		// o nome do cliente aprovado não é tocado
		assertThat(escalarNoCliente(aprovado.clienteId(), String.class, "SELECT nome FROM cliente")).isNotEqualTo("cliente encerrado #" + aprovado.clienteId());
		// o cliente fica encerrado e os aceites ficam (5 anos)
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("encerrado");
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(6L);
		assertThat(escalarNaCamada(Boolean.class, "SELECT dados_apagados_em IS NOT NULL FROM equipe.ativacao WHERE cliente_id = ?", p.clienteId())).isTrue();
		// o aprovado não foi tocado
		assertThat(escalarNoCliente(aprovado.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isEqualTo(1L);
		assertThat(escalarNoCliente(aprovado.clienteId(), Long.class, "SELECT count(*) FROM painel_usuario")).isEqualTo(1L);
		// no dia seguinte não há mais o que fazer
		assertThat(ForaDoContexto.chamar(() -> parte.expurgar())).isEmpty();
	}

	@Test
	void cau2_5_a_ficha_avisa_quando_o_whatsapp_ja_esta_em_outro_cadastro_e_nao_bloqueia() {
		var a = novoPendente("a@clinica.com.br");
		var b = novoPendente("b@clinica.com.br");
		var c = novoPendente("c@clinica.com.br");
		preencherEEnviar(a, "Clínica A");
		preencherEEnviar(b, "Clínica B");
		var outro = respostasCompletas("Clínica C");
		outro.put("whatsapp", "(21) 99876-5432");
		assertThat(status(salvarRascunho(c, outro))).isEqualTo(200);

		var fichaA = corpo(obter("/api/equipe/cadastros/" + a.clienteId(), tokenDaEquipe()));
		var avisos = fichaA.get("whatsapp_em_outros_cadastros");
		assertThat(avisos).hasSize(1);
		assertThat(avisos.get(0).get("id").asLong()).isEqualTo(b.clienteId());
		assertThat(avisos.get(0).get("situacao").asString()).isEqualTo("pendente");
		assertThat(corpo(obter("/api/equipe/cadastros/" + b.clienteId(), tokenDaEquipe())).get("whatsapp_em_outros_cadastros")).hasSize(1);
		assertThat(corpo(obter("/api/equipe/cadastros/" + c.clienteId(), tokenDaEquipe())).get("whatsapp_em_outros_cadastros")).isEmpty();
		// aviso, não bloqueio: aprovar o cadastro repetido continua valendo
		assertThat(status(aprovar(a.clienteId()))).isEqualTo(200);
	}
}
