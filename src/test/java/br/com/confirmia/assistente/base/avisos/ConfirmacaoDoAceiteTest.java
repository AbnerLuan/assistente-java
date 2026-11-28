package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.email.Email;

/**
 * Spec J, D2: a confirmação de cada aceite de termos por e-mail (CAJ.10 a CAJ.14 e CAJ.16), pelos três caminhos: a verificação do cadastro (C2), o painel e o aceite manual
 * da equipe (C1). O envio é em segundo plano (uma thread sem contexto), por isso os testes esperam o e-mail. Carteiro falso, nada na rede.
 */
class ConfirmacaoDoAceiteTest extends BaseDosAvisos {

	private List<Email> confirmacoes() {
		return carteiro.enviados().stream().filter(e -> e.chaveDeIdempotencia().startsWith("aceite:")).toList();
	}

	private void esperarConfirmacoes(int quantas) {
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(confirmacoes()).hasSize(quantas));
	}

	/** Dá um instante para um e-mail que NÃO deve sair (o segundo plano já teria saído). */
	private void garantirQueNaoSai() throws InterruptedException {
		Thread.sleep(700);
		assertThat(confirmacoes()).isEmpty();
	}

	private static String sha256(String texto) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
	}

	private ClienteCriado clienteComResponsavel(String email) {
		var criado = criarCliente("Clínica do Aceite", email);
		liberarDaTrocaDeSenha(criado);
		// o convite da C1 também sai pelo carteiro: o que interessa aqui são só as confirmações de aceite
		return criado;
	}

	@Test
	void caj10_a_verificacao_do_cadastro_confirma_os_dois_aceites_ao_email_da_conta() throws Exception {
		cadastrar("ana@clinica.exemplo.test");
		String token = carteiro.tokenDoUltimo();
		var r = verificar(token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);

		esperarConfirmacoes(1);
		var email = confirmacoes().getFirst();
		assertThat(email.para()).isEqualTo("ana@clinica.exemplo.test");
		long primeiro = contar("SELECT min(id) FROM aceite");
		assertThat(email.chaveDeIdempotencia()).isEqualTo("aceite:" + primeiro);
		assertThat(email.texto()).contains("Termos de uso, versão 2").contains("Política de privacidade, versão 2")
				.contains("https://app.deuretorno.com.br/api/conta/termos/termos-de-uso/2")
				.contains("https://app.deuretorno.com.br/api/conta/termos/privacidade/2");
		assertThat(email.html()).contains("/api/conta/termos/privacidade/2");
	}

	@Test
	void caj11_o_aceite_pelo_painel_confirma_ao_responsavel_que_aceitou() {
		var a = clienteComResponsavel("resp@clinica.exemplo.test");
		var r = enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termo-do-teste", "versao", "2"), Map.of("documento", "contrato-de-servico", "versao", "2"))));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);

		esperarConfirmacoes(1);
		var email = confirmacoes().getFirst();
		assertThat(email.para()).isEqualTo("resp@clinica.exemplo.test");
		assertThat(email.texto()).contains("Termo do teste, versão 2").contains("Contrato de serviço, versão 2").contains("/api/conta/termos/termo-do-teste/2");
		assertThat(email.chaveDeIdempotencia()).isEqualTo("aceite:" + escalarNoCliente(a.clienteId(), Long.class, "SELECT min(id) FROM aceite"));
	}

	@Test
	void caj12_o_aceite_manual_da_equipe_confirma_ao_responsavel_do_cliente_nao_a_equipe() {
		var a = clienteComResponsavel("resp@clinica.exemplo.test");
		var r = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "termo-de-risco-da-conexao", "versao", "2", "evidencia", "Aceitou por escrito no WhatsApp de suporte em 12/10"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);

		esperarConfirmacoes(1);
		var email = confirmacoes().getFirst();
		assertThat(email.para()).isEqualTo("resp@clinica.exemplo.test");
		assertThat(email.texto()).contains("Termo de risco da conexão do WhatsApp, versão 2");
		assertThat(carteiro.enviados()).extracting(Email::para).doesNotContain("equipe@exemplo.test");
	}

	@Test
	void caj13_aceitar_de_novo_o_que_ja_foi_aceito_nao_envia_nada() throws Exception {
		var a = clienteComResponsavel("resp@clinica.exemplo.test");
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		String corpo = json("documentos", List.of(Map.of("documento", "termo-do-teste", "versao", "2")));
		assertThat(status(enviar("POST", "/api/conta/aceites", token, corpo))).isEqualTo(201);
		esperarConfirmacoes(1);

		assertThat(status(enviar("POST", "/api/conta/aceites", token, corpo))).isEqualTo(201);
		Thread.sleep(700);
		assertThat(confirmacoes()).hasSize(1);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(1);
	}

	@Test
	void caj14_se_o_envio_falha_o_aceite_continua_gravado_e_a_resposta_e_a_mesma() throws Exception {
		var a = clienteComResponsavel("resp@clinica.exemplo.test");
		carteiro.falhar();
		var r = enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termo-do-teste", "versao", "2"))));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(1);
		garantirQueNaoSai();

		// carteiro desligado (sem provedor): o mesmo, sem erro
		carteiro.zerar();
		carteiro.desligar();
		r = enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "2"))));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(2);
		garantirQueNaoSai();
	}

	@Test
	void caj16_o_link_do_email_abre_sem_sessao_e_o_texto_tem_o_sha256_do_manifesto() throws Exception {
		var a = clienteComResponsavel("resp@clinica.exemplo.test");
		enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "2"))));
		esperarConfirmacoes(1);
		String link = confirmacoes().getFirst().texto().lines().filter(l -> l.contains("http")).findFirst().orElseThrow();
		String caminho = link.substring(link.indexOf("/api/"));

		var r = obter(caminho.strip(), null);

		assertThat(status(r)).isEqualTo(200);
		String esperado = corpo(obter("/api/conta/termos", null)).get(0).get("sha256").asString();
		assertThat(sha256(texto(r))).isEqualTo(esperado);
	}
}
