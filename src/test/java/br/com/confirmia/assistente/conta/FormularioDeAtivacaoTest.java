package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/**
 * Spec C, C3, D9, D8 e D20, CAC.17: o responsável de um cliente {@code pendente} salva o formulário em partes e o envia uma vez, com o aceite dos quatro documentos; o envio avisa a
 * equipe por e-mail (nunca derruba o envio); enviar de novo dá {@code 409}, enviar sem um aceite dá {@code 422}; um cliente nunca lê o formulário de outro.
 */
@ExtendWith(OutputCaptureExtension.class)
class FormularioDeAtivacaoTest extends BaseDaAtivacao {

	@Test
	void cac17_salva_em_partes_e_envia_com_os_quatro_aceites() {
		var p = novoPendente("ana@clinica.com.br");
		// nada salvo ainda
		var vazio = obter("/api/conta/ativacao", p.sessao());
		assertThat(status(vazio)).isEqualTo(200);
		assertThat(corpo(vazio).get("estado").asString()).isEqualTo("nenhum");
		assertThat(corpo(vazio).get("enviado_em").isNull()).isTrue();
		assertThat(corpo(vazio).get("respostas")).isEmpty();
		assertThat(corpo(vazio).get("aceites_do_envio")).hasSize(4);
		assertThat(corpo(obter("/api/conta/situacao", p.sessao())).get("formulario").asString()).isEqualTo("nenhum");

		// primeiro passo: só o celular (o formulário é celular primeiro)
		var passo1 = salvarRascunho(p, Map.of("whatsapp", "(11) 91234-5678", "cidade", "  Cidade de Teste "));
		assertThat(status(passo1)).as(texto(passo1)).isEqualTo(200);
		assertThat(corpo(passo1).get("estado").asString()).isEqualTo("rascunho");
		assertThat(corpo(passo1).get("respostas").get("whatsapp").asString()).as("55 + os 11 dígitos").isEqualTo("5511912345678");
		assertThat(corpo(passo1).get("respostas").get("cidade").asString()).isEqualTo("Cidade de Teste");
		assertThat(corpo(obter("/api/conta/situacao", p.sessao())).get("formulario").asString()).isEqualTo("rascunho");

		// o resto, em outro passo
		var completo = respostasCompletas("Clínica Aurora");
		var passo2 = salvarRascunho(p, completo);
		assertThat(status(passo2)).as(texto(passo2)).isEqualTo(200);
		assertThat(corpo(passo2).get("respostas").get("documento").asString()).as("sem pontuação, em maiúsculas").isEqualTo("11222333000181");
		assertThat(corpo(passo2).get("enviado_em").isNull()).isTrue();

		// envia com os quatro aceites
		var enviado = enviarFormulario(p, aceitesDoEnvio());
		assertThat(status(enviado)).as(texto(enviado)).isEqualTo(200);
		assertThat(corpo(enviado).get("estado").asString()).isEqualTo("enviado");
		assertThat(corpo(enviado).get("enviado_em").asString()).isNotBlank();
		assertThat(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT enviado_em IS NOT NULL FROM formulario_de_ativacao")).isTrue();
		assertThat(corpo(obter("/api/conta/situacao", p.sessao())).get("formulario").asString()).isEqualTo("enviado");

		// quatro linhas de aceite, do usuário, pelo painel, com hash, IP e data (mais as duas do cadastro)
		var aceites = linhasNoCliente(p.clienteId(),
				"SELECT documento, versao, sha256, origem, usuario_id, ip FROM aceite WHERE origem = 'painel' ORDER BY documento");
		assertThat(aceites).hasSize(4);
		assertThat(aceites).extracting(l -> l.get("documento")).containsExactlyInAnyOrder("contrato-de-servico", "tratamento-de-dados", "termo-do-teste",
				"termo-de-risco-da-conexao");
		assertThat(aceites).allSatisfy(l -> {
			assertThat(l.get("usuario_id")).isEqualTo(p.usuarioId());
			assertThat((String) l.get("sha256")).hasSize(64);
			assertThat(l.get("ip")).isNotNull();
		});
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(6L);

		// o aviso à equipe (D20): para o endereço configurado, com o nome da clínica e o ritmo da semana
		var avisos = carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test")).toList();
		assertThat(avisos).hasSize(1);
		assertThat(avisos.getFirst().assunto()).contains("Clínica Aurora");
		assertThat(avisos.getFirst().texto()).contains("Clínica Aurora enviou o cadastro").contains("0 aprovado(s) nos últimos 7 dias");
	}

	@Test
	void cac17_enviar_de_novo_da_409_e_depois_de_enviado_o_rascunho_nao_muda() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		long avisos = carteiro.enviados().size();

		var de_novo = enviarFormulario(p, aceitesDoEnvio());
		assertThat(status(de_novo)).isEqualTo(409);
		assertThat(detalhe(de_novo)).isEqualTo("formulario_enviado");
		// também sem aceites: o 409 vem antes
		assertThat(status(enviarFormulario(p, List.of()))).isEqualTo(409);
		// nenhuma linha de aceite a mais, nenhum aviso a mais
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE origem = 'painel'")).isEqualTo(4L);
		assertThat(carteiro.enviados()).hasSize((int) avisos);
		// depois de enviado só a equipe muda
		var mudar = salvarRascunho(p, Map.of("cidade", "Outra"));
		assertThat(status(mudar)).isEqualTo(409);
		assertThat(detalhe(mudar)).isEqualTo("formulario_enviado");
		assertThat(corpo(obter("/api/conta/ativacao", p.sessao())).get("respostas").get("cidade").asString()).isEqualTo("Cidade de Teste");
	}

	@Test
	void cac17_enviar_sem_algum_aceite_da_422_e_nada_e_marcado() {
		var p = novoPendente("ana@clinica.com.br");
		assertThat(status(salvarRascunho(p, respostasCompletas("Clínica Aurora")))).isEqualTo(200);

		// falta um dos quatro
		var faltando = enviarFormulario(p, aceitesDoEnvio().subList(0, 3));
		assertThat(status(faltando)).isEqualTo(422);
		// nenhum
		assertThat(status(enviarFormulario(p, List.of()))).isEqualTo(422);
		// versão que não é a vigente
		var antiga = new java.util.ArrayList<>(aceitesDoEnvio());
		antiga.set(0, Map.of("documento", "contrato-de-servico", "versao", "0.9"));
		assertThat(status(enviarFormulario(p, antiga))).isEqualTo(422);
		// documento do cadastro no lugar de um do envio, e documento repetido
		var fora = new java.util.ArrayList<>(aceitesDoEnvio());
		fora.set(0, Map.of("documento", "termos-de-uso", "versao", "2"));
		assertThat(status(enviarFormulario(p, fora))).isEqualTo(422);
		var repetido = new java.util.ArrayList<>(aceitesDoEnvio());
		repetido.set(1, repetido.get(0));
		assertThat(status(enviarFormulario(p, repetido))).isEqualTo(422);
		// corpo com campo a mais
		assertThat(status(enviar("POST", "/api/conta/ativacao/enviar", p.sessao(), json("aceites", aceitesDoEnvio(), "extra", 1)))).isEqualTo(422);

		assertThat(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT enviado_em IS NULL FROM formulario_de_ativacao")).as("nada foi marcado").isTrue();
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE origem = 'painel'")).isZero();
		assertThat(carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test"))).isEmpty();
		// e com os quatro, passa
		assertThat(status(enviarFormulario(p, aceitesDoEnvio()))).isEqualTo(200);
	}

	@Test
	void cac17_enviar_com_campo_obrigatorio_faltando_da_422() {
		var p = novoPendente("ana@clinica.com.br");
		// nunca salvou nada
		assertThat(status(enviarFormulario(p, aceitesDoEnvio()))).isEqualTo(422);
		var incompleto = respostasCompletas("Clínica Aurora");
		incompleto.remove("razao_social");
		// spec I, I4: os serviços não são mais exigidos (o passo saiu do formulário)
		incompleto.remove("servicos_e_precos");
		assertThat(status(salvarRascunho(p, incompleto))).isEqualTo(200);
		var r = enviarFormulario(p, aceitesDoEnvio());
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).contains("razao_social").doesNotContain("servicos_e_precos").doesNotContain("cidade");
		assertThat(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT enviado_em IS NULL FROM formulario_de_ativacao")).isTrue();
		// os opcionais não impedem
		incompleto = respostasCompletas("Clínica Aurora");
		incompleto.remove("perguntas_frequentes");
		incompleto.remove("como_conheceu");
		assertThat(status(salvarRascunho(p, incompleto))).isEqualTo(200);
		assertThat(status(enviarFormulario(p, aceitesDoEnvio()))).isEqualTo(200);
	}

	@Test
	void cac17_o_cliente_nunca_le_o_formulario_de_outro() {
		var a = novoPendente("a@clinica-a.com.br");
		var b = novoPendente("b@clinica-b.com.br");
		assertThat(status(salvarRascunho(a, respostasCompletas("Clínica A")))).isEqualTo(200);
		assertThat(status(salvarRascunho(b, Map.of("nome_da_clinica", "Clínica B")))).isEqualTo(200);

		assertThat(corpo(obter("/api/conta/ativacao", a.sessao())).get("respostas").get("nome_da_clinica").asString()).isEqualTo("Clínica A");
		var deB = corpo(obter("/api/conta/ativacao", b.sessao())).get("respostas");
		assertThat(deB.get("nome_da_clinica").asString()).isEqualTo("Clínica B");
		assertThat(deB.has("razao_social")).isFalse();
		// o B enviando não toca no A
		assertThat(status(enviarFormulario(b, aceitesDoEnvio()))).isEqualTo(422);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isEqualTo(1L);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao WHERE tenant_id = ?", b.clienteId())).isZero();
		// o usuário da instalação (cliente 1) não vê nenhum
		assertThat(jdbc.sql("SELECT count(*) FROM formulario_de_ativacao").query(Long.class).single()).isZero();
	}

	@Test
	void so_o_responsavel_salva_e_envia_e_so_com_o_cliente_pendente() {
		var p = novoPendente("ana@clinica.com.br");
		// um segundo usuário do mesmo cliente (semeado: o cliente não gerencia usuários nesta entrega)
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + p.clienteId()
						+ ", 'colega@clinica.com.br', 'Colega', 'x', false, now(), now())");
		long colega = escalarNoCliente(p.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'colega@clinica.com.br'");
		String tokenDoColega = tokenDoUsuarioNoCliente(colega);
		assertThat(status(obter("/api/conta/ativacao", tokenDoColega))).as("qualquer usuário do cliente lê o dele").isEqualTo(200);
		var salvar = enviar("PUT", "/api/conta/ativacao", tokenDoColega, json("respostas", Map.of("cidade", "X")));
		assertThat(status(salvar)).isEqualTo(403);
		assertThat(detalhe(salvar)).isEqualTo("responsavel");
		assertThat(status(enviar("POST", "/api/conta/ativacao/enviar", tokenDoColega, json("aceites", aceitesDoEnvio())))).isEqualTo(403);

		// um cliente ativo (criado pela equipe) não tem o que preencher
		var ativo = criarCliente("Clínica Ativa", "ativa@exemplo.com.br");
		liberarDaTrocaDeSenha(ativo);
		var r = enviar("PUT", "/api/conta/ativacao", tokenDoUsuarioNoCliente(ativo.usuarioId()), json("respostas", Map.of("cidade", "X")));
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("cliente_nao_pendente");
	}

	@Test
	void campos_invalidos_dao_422_com_o_campo_e_nada_e_gravado() {
		var p = novoPendente("ana@clinica.com.br");
		var ruins = new LinkedHashMap<String, Object>();
		ruins.put("documento", "123");
		ruins.put("whatsapp", "12");
		ruins.put("conversas_por_dia", "muitas");
		ruins.put("nicho", "pet");
		ruins.put("cidade", "x".repeat(81));
		ruins.put("campo_que_nao_existe", "x");
		var r = salvarRascunho(p, ruins);
		assertThat(status(r)).isEqualTo(422);
		var campos = corpo(r).get("detail").toString();
		for (String campo : List.of("documento", "whatsapp", "conversas_por_dia", "nicho", "cidade", "campo_que_nao_existe")) {
			assertThat(campos).as(campo).contains(campo);
		}
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
		// tipo errado, corpo sem respostas, respostas que não é objeto, campo extra no corpo
		assertThat(status(salvarRascunho(p, Map.of("cidade", 5)))).isEqualTo(422);
		assertThat(status(enviar("PUT", "/api/conta/ativacao", p.sessao(), "{}"))).isEqualTo(422);
		assertThat(status(enviar("PUT", "/api/conta/ativacao", p.sessao(), "{\"respostas\": []}"))).isEqualTo(422);
		assertThat(status(enviar("PUT", "/api/conta/ativacao", p.sessao(), "{\"respostas\": {}, \"x\": 1}"))).isEqualTo(422);
		// CNPJ com letras (formato novo) e CPF passam; vazio e nulo apagam o campo
		assertThat(status(salvarRascunho(p, Map.of("documento", "12.ABC.345/01DE-35")))).isEqualTo(200);
		assertThat(corpo(obter("/api/conta/ativacao", p.sessao())).get("respostas").get("documento").asString()).isEqualTo("12ABC34501DE35");
		var apagar = new LinkedHashMap<String, Object>();
		apagar.put("documento", null);
		apagar.put("cidade", "  ");
		assertThat(status(salvarRascunho(p, apagar))).isEqualTo(200);
		assertThat(corpo(obter("/api/conta/ativacao", p.sessao())).get("respostas")).isEmpty();
	}

	@Test
	void o_aviso_a_equipe_nunca_derruba_o_envio_e_nao_vaza_o_conteudo(CapturedOutput saida) {
		var p = novoPendente("ana@clinica.com.br");
		assertThat(status(salvarRascunho(p, respostasCompletas("Clínica Aurora")))).isEqualTo(200);
		carteiro.desligar();
		var r = enviarFormulario(p, aceitesDoEnvio());
		assertThat(status(r)).as("sem carteiro o envio vale igual").isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT enviado_em IS NOT NULL FROM formulario_de_ativacao")).isTrue();
		assertThat(saida.getAll()).doesNotContain("ana@clinica.com.br").doesNotContain("11222333000181").doesNotContain("Limpeza de pele");
	}

	@Test
	void o_nome_da_clinica_e_texto_livre_uma_linha_no_assunto_e_escapado_no_html() {
		var p = novoPendente("ana@clinica.com.br");
		var respostas = respostasCompletas("Clínica <b>Aurora</b>\nBcc: alguem@exemplo.test");
		assertThat(status(salvarRascunho(p, respostas))).isEqualTo(200);
		assertThat(status(enviarFormulario(p, aceitesDoEnvio()))).isEqualTo(200);
		var aviso = carteiro.ultimo();
		assertThat(aviso.para()).isEqualTo("equipe@exemplo.test");
		assertThat(aviso.assunto()).doesNotContain("\n").doesNotContain("\r").contains("Bcc: alguem@exemplo.test");
		assertThat(aviso.html()).contains("&lt;b&gt;Aurora&lt;/b&gt;").doesNotContain("<b>Aurora</b>");
	}

	@Test
	void documento_com_letra_que_o_toUpperCase_leva_para_ascii_e_recusado() {
		var p = novoPendente("ana@clinica.com.br");
		// "ı" (i sem ponto) e "ſ" (s longo) viram "I" e "S" no toUpperCase: um documento não pode virar outro por isso
		for (String falso : List.of("ı".repeat(11), "ſ".repeat(14), "1122233300ı", "ABCDEFGHIJKſ0A")) {
			var r = salvarRascunho(p, Map.of("documento", falso));
			assertThat(status(r)).as(falso).isEqualTo(422);
			assertThat(texto(r)).contains("documento");
		}
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
		// minúsculas ASCII seguem valendo e viram maiúsculas
		var ok = salvarRascunho(p, Map.of("documento", "ab.cde.fgh/0001-95"));
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);
		assertThat(corpo(ok).get("respostas").get("documento").asString()).isEqualTo("ABCDEFGH000195");
	}

	@Test
	void nul_e_surrogate_solto_dao_422_e_o_tamanho_conta_code_points() {
		var p = novoPendente("ana@clinica.com.br");
		var barraU = "\\u";
		// NUL escapado no JSON
		var nul = enviar("PUT", "/api/conta/ativacao", p.sessao(), "{\"respostas\": {\"cidade\": \"a" + barraU + "0000b\"}}");
		assertThat(status(nul)).as(texto(nul)).isEqualTo(422);
		// surrogate solto (metade de um emoji)
		var solto = enviar("PUT", "/api/conta/ativacao", p.sessao(), "{\"respostas\": {\"cidade\": \"a" + barraU + "d800b\"}}");
		assertThat(status(solto)).as(texto(solto)).isEqualTo(422);
		assertThat(texto(solto)).contains("cidade");
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
		// o limite de 120 do nome é em code points: 120 emojis (240 unidades UTF-16) passam e 121 não
		String emoji = new String(Character.toChars(0x1F600));
		assertThat(status(salvarRascunho(p, Map.of("nome_da_clinica", emoji.repeat(120))))).isEqualTo(200);
		assertThat(status(salvarRascunho(p, Map.of("nome_da_clinica", emoji.repeat(121))))).isEqualTo(422);
		assertThat(corpo(obter("/api/conta/ativacao", p.sessao())).get("respostas").get("nome_da_clinica").asString()).isEqualTo(emoji.repeat(120));
	}

	@Test
	void dois_envios_ao_mesmo_tempo_um_ganha_e_so_ha_quatro_aceites_e_um_aviso() throws Exception {
		var p = novoPendente("ana@clinica.com.br");
		assertThat(status(salvarRascunho(p, respostasCompletas("Clínica Aurora")))).isEqualTo(200);
		var largada = new java.util.concurrent.CountDownLatch(1);
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var a = pool.submit(() -> {
				largada.await();
				return status(enviarFormulario(p, aceitesDoEnvio()));
			});
			var b = pool.submit(() -> {
				largada.await();
				return status(enviarFormulario(p, aceitesDoEnvio()));
			});
			largada.countDown();
			assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
		}
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE origem = 'painel'")).isEqualTo(4L);
		assertThat(carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test"))).hasSize(1);
	}

	@Autowired
	private FormularioDeAtivacao formulario;

	@Test
	void a_gravacao_so_vale_com_o_cliente_pendente_na_propria_instrucao_e_o_envio_trava_a_linha() throws Exception {
		var p = novoPendente("ana@clinica.com.br");
		var id = new IdDoCliente(p.clienteId());
		var completas = new LinkedHashMap<String, String>();
		respostasCompletas("Clínica Aurora").forEach((k, v) -> completas.put(k, String.valueOf(v)));
		br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> ContextoDoCliente.executar(id, () -> formulario.salvar(completas)));
		// o cliente deixa de ser pendente entre a conferência da rota e a gravação: nenhuma das duas grava
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(p.clienteId(), "UPDATE cliente SET situacao = 'ativo'");
		for (java.util.concurrent.Callable<Object> operacao : List.<java.util.concurrent.Callable<Object>>of(() -> formulario.salvar(Map.of("cidade", "Outra")),
				() -> formulario.marcarEnviado())) {
			assertThatThrownBy(() -> br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> ContextoDoCliente.executar(id, operacao)))
					.isInstanceOfSatisfying(ErroHttp.class, e -> {
						assertThat(e.status()).isEqualTo(409);
						assertThat(e.getMessage()).contains("cliente_nao_pendente");
					});
		}
		assertThat(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT enviado_em IS NULL FROM formulario_de_ativacao")).isTrue();
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT respostas ->> 'cidade' FROM formulario_de_ativacao")).isEqualTo("Cidade de Teste");
	}

	@Test
	void sem_sessao_a_rota_nao_abre() {
		assertThat(status(obter("/api/conta/ativacao", null))).isEqualTo(401);
		assertThat(status(enviar("PUT", "/api/conta/ativacao", null, json("respostas", Map.of())))).isEqualTo(401);
	}

	@Test
	void cau2_4_documento_com_digito_errado_ou_repetido_da_422_com_a_mensagem_e_nada_e_gravado() {
		var p = novoPendente("ana@clinica.com.br");
		for (String ruim : List.of("11.222.333/0001-82", "99999999999", "11111111111", "00000000000000", "529.982.247-26", "12.ABC.345/01DE-36")) {
			var r = salvarRascunho(p, Map.of("documento", ruim));
			assertThat(status(r)).as(ruim).isEqualTo(422);
			assertThat(texto(r)).as(ruim).contains("Value error, ").containsPattern("C(PF|NPJ) inválido");
		}
		assertThat(texto(salvarRascunho(p, Map.of("documento", "99999999999")))).contains("CPF inválido");
		assertThat(texto(salvarRascunho(p, Map.of("documento", "11222333000182")))).contains("CNPJ inválido");
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
	}

	@Test
	void cau2_4_cpf_e_cnpj_validos_passam_e_o_salvo_nao_tem_pontuacao() {
		var p = novoPendente("ana@clinica.com.br");
		var cpf = salvarRascunho(p, Map.of("documento", "529.982.247-25"));
		assertThat(status(cpf)).as(texto(cpf)).isEqualTo(200);
		assertThat(corpo(cpf).get("respostas").get("documento").asString()).isEqualTo("52998224725");
		var cnpj = salvarRascunho(p, Map.of("documento", "12.abc.345/01de-35"));
		assertThat(status(cnpj)).as(texto(cnpj)).isEqualTo(200);
		assertThat(corpo(cnpj).get("respostas").get("documento").asString()).isEqualTo("12ABC34501DE35");
	}

	@Test
	void cau2_5_whatsapp_invalido_da_422_e_o_valido_e_gravado_com_55() {
		var p = novoPendente("ana@clinica.com.br");
		for (String ruim : List.of("44999999999", "(10) 91234-5678", "(11) 1234-5678", "(11) 8123-45678", "1191234567", "(11) 99999-9999")) {
			var r = salvarRascunho(p, Map.of("whatsapp", ruim));
			assertThat(status(r)).as(ruim).isEqualTo(422);
			assertThat(texto(r)).as(ruim).contains("whatsapp").contains("Value error, ");
		}
		assertThat(escalarNoCliente(p.clienteId(), Long.class, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
		var ok = salvarRascunho(p, Map.of("whatsapp", "+55 (44) 99876-5432"));
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);
		assertThat(corpo(ok).get("respostas").get("whatsapp").asString()).isEqualTo("5544998765432");
	}
}
