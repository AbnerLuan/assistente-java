package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Fechamento da P1 (spec P): auditoria fail-closed, o CSV só na instalação, o destaque do Início por número com horário, instruções só com espaço, a auditoria do detalhe por
 * qualquer forma da URI (D17.4), o motivo livre da fila (D17.1) e a validação do número do suporte (D3). Tudo sintético, sem rede.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class FechamentoDoP1QaTest extends BaseDoPainelDoCliente {

	private static final String MARCA = "SEGREDO-SAUDE";
	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
	}

	private String linhasDeGet() {
		return comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'GET'");
	}

	private static void semear(String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos);
	}

	@Test
	void cap7_se_a_gravacao_da_auditoria_falha_o_detalhe_da_500_sem_conteudo() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		PostgresDeTeste.gatilho("falha_aud_leitura", "BEFORE INSERT", "painel_auditoria", null, "auditoria indisponivel");
		var r = obterFora("/api/atendimento/conversas/211", acesso);
		assertThat(status(r)).isEqualTo(500);
		assertThat(texto(r)).doesNotContain("Contato").doesNotContain("whatsapp").doesNotContain("ola");
	}

	@Test
	void cap7_o_csv_dos_indicadores_da_403_fora_da_instalacao_e_200_na_instalacao() {
		assertThat(status(obterFora("/api/atendimento/indicadores.csv", tokenDeB))).isEqualTo(403);
		assertThat(status(obterFora("/api/atendimento/indicadores.csv", tokenDoDonoDaEquipe()))).isEqualTo(200);
	}

	@Test
	void cap4_o_texto_das_instrucoes_nao_marca_o_passo_so_a_revisao_marca() {
		// P2 (D14): o fato do passo "revisar as instruções" deixou de ser o texto gravado e passou a ser a revisão em painel_do_cliente
		semear("UPDATE atendimento_config SET ia_instrucoes = E' \\n\\t ' WHERE numero_id = 201");
		assertThat(texto(painelComo(tokenDeB))).contains("\"passo\":\"instrucoes\",\"feito\":false");
		semear("UPDATE atendimento_config SET ia_instrucoes = 'Atenda bem' WHERE numero_id = 201");
		assertThat(texto(painelComo(tokenDeB))).contains("\"passo\":\"instrucoes\",\"feito\":false");
		semear("INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())");
		assertThat(texto(painelComo(tokenDeB))).contains("\"passo\":\"instrucoes\",\"feito\":true");
	}

	@Test
	void cap4_sem_nenhum_horario_o_destaque_e_null_e_com_horario_vem_o_numero() {
		assertThat(corpo(obterFora("/api/cliente/inicio", tokenDeB)).get("fora_do_horario").isNull()).isFalse();
		semear("UPDATE atendimento_config SET horario_json = '{}' WHERE numero_id = 201");
		var i = corpo(obterFora("/api/cliente/inicio", tokenDeB));
		assertThat(i.get("fora_do_horario").isNull()).isTrue();
		assertThat(i.get("anterior").get("fora_do_horario").isNull()).isTrue();
	}

	@Test
	void cap4_um_numero_sem_horario_nao_apaga_o_destaque_de_quem_tem_horario() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		semear("UPDATE atendimento_config SET horario_json = '{}' WHERE numero_id = 202");
		var i = corpo(obterFora("/api/cliente/inicio", tokenDeB));
		assertThat(i.get("fora_do_horario").isNull()).as("o 201 tem horário").isFalse();
		assertThat(i.get("anterior").get("fora_do_horario").isNull()).isFalse();
		semear("UPDATE atendimento_config SET horario_json = '{}' WHERE numero_id = 201");
		assertThat(corpo(obterFora("/api/cliente/inicio", tokenDeB)).get("fora_do_horario").isNull()).as("nenhum número com horário").isTrue();
	}

	@Test
	void cap4_a_chave_ligada_sem_a_funcao_da_403() {
		assertThat(status(obterFora("/api/cliente/inicio", usuarioDoCliente(2, 295, "sem.perm", Map.of())))).isEqualTo(403);
	}

	@Test
	void d17_4_o_detalhe_por_qualquer_forma_da_uri_gera_a_linha_ou_da_4xx() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		String[] formas = {"/api/atendimento/conversas/211", "/api/atendimento/conversas//211", "/api//atendimento/conversas/211",
				"/api/atendimento/conversas/211;x=1", "/api/atendimento/conversas;x=1/211", "/api/atendimento/conversas/./211",
				"/api/atendimento/conversas/%32%31%31", "/api/atendimento/%63onversas/211", "/api/atendimento/conversas/211/",
				"/api/atendimento/../atendimento/conversas/211", "/API/atendimento/conversas/211", "/api/atendimento/Conversas/211",
				"/api/atendimento/conversas/211.json", "/api/atendimento/conversas/211?x=/y"};
		long linhas = 0;
		for (String forma : formas) {
			relogio.avancar(Duration.ofMinutes(31));
			int status = status(obterFora(forma, acesso));
			if (status == 200) {
				linhas++;
			}
			assertThat(status == 200 || (status >= 400 && status < 500)).as(forma + " -> " + status).isTrue();
			assertThat(linhasDeGet()).as("200 sem linha de auditoria em " + forma).isEqualTo(String.valueOf(linhas));
		}
		assertThat(linhas).isPositive();
	}

	private void motivoLivre() {
		semear("UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = '2026-10-15T13:02:00', motivo_transferencia = '" + MARCA
				+ " tratamento X' WHERE conversa_id = 211",
				"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (211, 'estado_alterado', 'ia', 'humano', 'ia', '{}', '2026-10-15T13:02:00')");
	}

	@Test
	void d17_1_o_motivo_livre_da_fila_so_sai_para_quem_ve_as_conversas() {
		motivoLivre();
		String semConversas = usuarioDoCliente(2, 291, "fila.b", Map.of("atendimento_fila", "ver", "atendimento_indicadores", "ver"));
		var fila = obterFora("/api/atendimento/aguardando", semConversas);
		assertThat(status(fila)).isEqualTo(200);
		assertThat(texto(fila)).doesNotContain(MARCA);
		assertThat(corpo(fila).get(0).get("motivo").isNull()).isTrue();
		assertThat(texto(obterFora("/api/atendimento/indicadores/sem-resposta", semConversas))).doesNotContain(MARCA);
		assertThat(texto(obterFora("/api/atendimento/aguardando", tokenDeB))).contains(MARCA);
	}

	@Test
	void d17_1_o_rotulo_fixo_das_automaticas_continua_saindo_sem_as_conversas() {
		semear("UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = '2026-10-15T13:02:00', motivo_transferencia = 'limite_hora' WHERE conversa_id = 211",
				"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (211, 'estado_alterado', 'ia', 'humano', 'sistema', '{}', '2026-10-15T13:02:00')");
		String semConversas = usuarioDoCliente(2, 291, "fila.b", Map.of("atendimento_fila", "ver"));
		assertThat(corpo(obterFora("/api/atendimento/aguardando", semConversas)).get(0).get("motivo").asString()).isEqualTo("limite de respostas por hora");
	}

	@Test
	void d3_suporte_whatsapp_invalido_derruba_a_subida_so_com_a_chave_ligada() {
		assertThatThrownBy(() -> new PainelDoClienteProperties(true, "abc")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new PainelDoClienteProperties(true, "123456789")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new PainelDoClienteProperties(true, "+5542999990000")).isInstanceOf(IllegalArgumentException.class);
		assertThat(new PainelDoClienteProperties(false, "abc").suporteWhatsapp()).isEmpty();
		assertThat(new PainelDoClienteProperties(true, "  ").suporteWhatsapp()).isEmpty();
		assertThat(new PainelDoClienteProperties(true, " 5500000000000 ").suporteWhatsapp()).isEqualTo("5500000000000");
	}
}
