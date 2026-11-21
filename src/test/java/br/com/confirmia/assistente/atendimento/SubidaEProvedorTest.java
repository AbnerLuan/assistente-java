package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA12.2 (D12): escolha do provedor e configuração lida na subida, recusada como no Python, sem citar o valor lido nem a chave.
 * lerProvedor em unidade (provedor.py:262-278) e a subida por contexto (provedor, nuvem sem chave, retenção).
 */
@Timeout(240)
class SubidaEProvedorTest extends BaseDoAtendimento {

	private static final String MSG_PROVEDOR = "ATENDIMENTO_PROVEDOR precisa ser empresa ou nuvem (ou ficar vazia, que é empresa)";
	private static final String MSG_NUVEM = "ATENDIMENTO_PROVEDOR=nuvem precisa da ANTHROPIC_API_KEY desta instalação no .env do atendimento";

	// port: test_spec12_nuvem.py::test_ca12_1_ausente_ou_empresa_e_empresa
	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "empresa", " empresa ", "\t" })
	void ca12_2_ausente_vazio_ou_empresa_e_empresa_com_ou_sem_chave(String valor) {
		assertThat(provedor.lerProvedor(valor, null)).isEqualTo("empresa");
		assertThat(provedor.lerProvedor(valor, "sk-ant-qualquer")).isEqualTo("empresa");
	}

	@Test
	void ca12_2_nuvem_com_espacos_vale_nuvem_se_ha_chave() {
		assertThat(provedor.lerProvedor(" nuvem ", "sk-ant-qualquer")).isEqualTo("nuvem");
	}

	// port: test_spec12_nuvem.py::test_ca12_2_provedor_desconhecido_derruba_sem_citar_o_valor
	@ParameterizedTest
	@ValueSource(strings = { "xyz", "NUVEM", "Empresa", "empresa,nuvem", "nuvem2", "valor-secreto-123", "nuvem\u0000", "nüvem" })
	void ca12_2_provedor_desconhecido_derruba_com_o_texto_do_python_sem_o_valor_nem_a_chave(String valor) {
		assertThatThrownBy(() -> provedor.lerProvedor(valor, "sk-ant-chave-secreta-000")).hasMessage(MSG_PROVEDOR)
			.satisfies(e -> assertThat(e.getMessage()).doesNotContain(valor).doesNotContain("sk-ant-chave-secreta-000"));
	}

	// port: test_spec12_nuvem.py::test_ca12_2_nuvem_sem_chave_derruba
	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t\n" })
	void ca12_2_nuvem_sem_chave_ou_chave_em_branco_derruba(String chave) {
		assertThatThrownBy(() -> provedor.lerProvedor("nuvem", chave)).hasMessage(MSG_NUVEM);
	}

	// port: test_spec12_nuvem.py::test_ca12_9_empresa_configurado_ignora_a_chave
	@Test
	void ca12_2_no_empresa_configurado_vem_da_empresa_e_ignora_a_chave_da_anthropic() {
		// o contexto de teste tem a chave sintética da falsa (só como sentinela) e provedor empresa
		assertThat(provedor.nuvemAtiva()).isFalse();
		empresa.configurado = false;
		assertThat(provedor.configurado()).as("a chave da Anthropic não torna o empresa configurado").isFalse();
		empresa.configurado = true;
		assertThat(provedor.configurado()).isTrue();
	}

	@Test
	void ca12_2_no_gateway_o_provedor_esta_configurado_mesmo_sem_endpoint() {
		empresa.configurado = false;
		empresa.gateway = true;
		assertThat(provedor.configurado()).isTrue();
	}

	// --- subida por contexto ---

	// port: test_spec12_nuvem.py::test_ca12_2_subida_com_provedor_desconhecido_falha_sem_vazar
	@Test
	void ca12_2_subida_com_provedor_desconhecido_falha_com_o_texto_e_sem_vazar() {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.provedor=valor-secreto-do-provedor",
				"--assistente.anthropic-api-key=sk-ant-chave-secreta-da-subida")).satisfies(e -> {
					String pilha = SubidaDoAtendimento.pilha(e);
					assertThat(pilha).contains(MSG_PROVEDOR).doesNotContain("valor-secreto-do-provedor")
						.doesNotContain("sk-ant-chave-secreta-da-subida");
				});
	}

	// port: test_spec12_nuvem.py::test_ca12_2_subida_nuvem_sem_chave_falha
	@ParameterizedTest
	@ValueSource(strings = { "", "   " })
	void ca12_2_subida_nuvem_sem_chave_falha_com_o_texto(String chave) {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.provedor=nuvem",
				"--assistente.anthropic-api-key=" + chave)).satisfies(e -> assertThat(SubidaDoAtendimento.pilha(e)).contains(MSG_NUVEM));
	}

	// port: test_spec12_nuvem.py::test_ca12_2_subida_nuvem_com_chave_sobe
	@Test
	void ca12_2_subida_nuvem_com_chave_sobe_e_o_provedor_e_nuvem() {
		try (var ctx = SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.provedor= nuvem ",
				"--assistente.anthropic-api-key=" + PonteDasFalsas.anthropicChave())) {
			var escolha = ctx.getBean(EscolhaDoProvedor.class);
			assertThat(escolha.nuvemAtiva()).isTrue();
			assertThat(escolha.configurado()).isTrue();
		}
	}

	@Test
	void ca12_2_subida_com_provedor_vazio_ou_empresa_sobe_como_empresa() {
		for (String v : new String[] { "", "empresa" }) {
			try (var ctx = SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.provedor=" + v)) {
				assertThat(ctx.getBean(EscolhaDoProvedor.class).nuvemAtiva()).isFalse();
			}
		}
	}

	// port: test_spec08_deploy.py (RETENCAO_*_DIAS na subida)
	@ParameterizedTest
	@ValueSource(strings = { "0", "3651", "-1", "1e3", "٣", "10000", "+5", "1.5", "abc", "18 0", "0000" })
	void ca12_2_retencao_de_mensagens_invalida_derruba_a_subida_sem_o_valor(String valor) {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.retencao-mensagens-dias=" + valor))
			.satisfies(e -> {
				String pilha = SubidaDoAtendimento.pilha(e);
				assertThat(pilha).contains("RETENCAO_MENSAGENS_DIAS precisa ser um número de dias de 1 a 3650");
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "3651", "٣" })
	void ca12_2_retencao_de_pedidos_invalida_derruba_a_subida_com_o_nome_certo(String valor) {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.retencao-pedidos-dias=" + valor))
			.satisfies(e -> assertThat(SubidaDoAtendimento.pilha(e))
				.contains("RETENCAO_PEDIDOS_DIAS precisa ser um número de dias de 1 a 3650"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "1", "3650", " 30 ", "0007" })
	void ca12_2_retencao_valida_ou_vazia_sobe(String valor) {
		try (var ctx = SubidaDoAtendimento.subir("ATENDIMENTO", "--assistente.atendimento.retencao-mensagens-dias=" + valor)) {
			assertThat(ctx.isActive()).isTrue();
		}
	}

	// --- config por número ---

	// port: test_spec04_atendimento.py::test_config_padrao_criada_para_cada_numero
	@Test
	void ca12_2_na_subida_todo_numero_sem_linha_ganha_uma_desligada_com_a_mensagem_padrao_e_a_existente_nao_muda() {
		config(numA, "modo", "sombra", "agrupamento_s", 33, "mensagem_transferencia", "texto do dono");
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		configs.garantirConfigs();
		long linhas = jdbc.sql("SELECT count(*) FROM atendimento_config").query(Long.class).single();
		long numeros = jdbc.sql("SELECT count(*) FROM numero").query(Long.class).single();
		assertThat(linhas).isEqualTo(numeros);
		var b = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numB).query().singleRow();
		assertThat(b.get("modo")).isEqualTo("desligado");
		assertThat(b.get("mensagem_transferencia")).isEqualTo("Vou verificar os detalhes com atenção e já te retorno.");
		assertThat(b.get("atualizado_em")).isEqualTo("2026-10-12T10:00:00");
		var a = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow();
		assertThat(a.get("modo")).isEqualTo("sombra");
		assertThat(num(a.get("agrupamento_s"))).isEqualTo(33);
		assertThat(a.get("mensagem_transferencia")).isEqualTo("texto do dono");
		// idempotente
		configs.garantirConfigs();
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config").query(Long.class).single()).isEqualTo(numeros);
	}

	// port: test_spec04_atendimento.py::test_config_criada_na_primeira_leitura_para_numero_novo
	@Test
	void ca12_2_config_de_numero_sem_linha_cria_a_linha_na_primeira_leitura() {
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(numA).query(Long.class).single())
			.isZero();
		var cfg = configs.config(numA);
		assertThat(cfg).isNotNull();
		var linha = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow();
		assertThat(linha.get("modo")).isEqualTo("desligado");
		assertThat(linha.get("mensagem_transferencia")).isEqualTo("Vou verificar os detalhes com atenção e já te retorno.");
		assertThat(num(linha.get("agrupamento_s"))).isEqualTo(8);
		assertThat(num(linha.get("carencia_s"))).isEqualTo(120);
		assertThat(num(linha.get("retorno_ia_min"))).isEqualTo(30);
		assertThat(linha.get("fuso")).isEqualTo("America/Sao_Paulo");
		assertThat(linha.get("horario_json")).isEqualTo("{}");
		assertThat(linha.get("papel")).isEqualTo("atendimento");
		assertThat(((Number) linha.get("limite_diario_usd")).doubleValue()).isEqualTo(1.0);
		// segunda leitura não reescreve
		jdbc.sql("UPDATE atendimento_config SET atualizado_em = 'marca' WHERE numero_id = ?").param(numA).update();
		configs.config(numA);
		assertThat(jdbc.sql("SELECT atualizado_em FROM atendimento_config WHERE numero_id = ?").param(numA).query(String.class)
			.single()).isEqualTo("marca");
	}

	// port: test_spec04_atendimento.py::test_ca04_3_gancho (GanchoNumeroCriado passa por garantirConfig)
	@Test
	void ca12_2_garantir_config_e_idempotente_e_nao_sobrescreve() {
		configs.garantirConfig(numA);
		config(numA, "modo", "ia_primeiro");
		configs.garantirConfig(numA);
		assertThat(jdbc.sql("SELECT modo FROM atendimento_config WHERE numero_id = ?").param(numA).query(String.class).single())
			.isEqualTo("ia_primeiro");
	}

	@Test
	void ca12_2_atualizar_config_so_toca_os_campos_dados_e_o_atualizado_em() {
		config(numA, "modo", "sombra");
		relogio.avancar(java.time.Duration.ofMinutes(5));
		config(numA, "agrupamento_s", 20);
		var l = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow();
		assertThat(l.get("modo")).isEqualTo("sombra");
		assertThat(num(l.get("agrupamento_s"))).isEqualTo(20);
		assertThat(l.get("atualizado_em")).isEqualTo("2026-10-12T10:05:00");
		// config de outro número intacta
		assertThat(configs.config(numB)).isNotNull();
		assertThat(jdbc.sql("SELECT modo FROM atendimento_config WHERE numero_id = ?").param(numB).query(String.class).single())
			.isEqualTo("desligado");
	}

	@Test
	void ca12_2_tem_conversa_aguardando_so_do_numero() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThat(configs.temConversaAguardando(numA)).isFalse();
		aguardando(c, "2026-10-12T09:00:00", "motivo", 0);
		assertThat(configs.temConversaAguardando(numA)).isTrue();
		assertThat(configs.temConversaAguardando(numB)).isFalse();
	}
}
