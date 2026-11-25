package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Portes menores: mensagem.pedido_id (spec 41), o texto da passagem pela nuvem (spec 43) e o nono dígito no pedido (nono_digito_empresa). */
@Timeout(240)
class PortesDiversosTest extends BaseDoAgendador {

	private static final String JID12 = "554299540171@s.whatsapp.net";
	private static final String CEL13 = "5542999540171";

	private void saidaIa(Map<String, Object> resp) {
		empresa.responder("responder", resp);
		ligar("ia_primeiro");
		cliente("vocês abrem sábado?");
		vencer(8);
		rodarAgendador();
	}

	// port: test_spec41_servidor.py::test_ca41_10_resposta_da_ia_grava_o_pedido_que_a_gerou
	@Test
	void ca12_30_a_resposta_da_ia_grava_o_id_inteiro_do_pedido_que_a_gerou() {
		saidaIa(Map.of("mensagens", List.of("Abrimos sim.", "Algo mais?")));
		var p = pedidoUnico();
		var ms = mensagensDaConversa();
		assertThat(ms.stream().map(m -> m.get("papel")).toList()).containsExactly("user", "assistant", "assistant");
		assertThat(ms.get(0).get("pedido_id")).isNull();
		assertThat(num(ms.get(1).get("pedido_id"))).isEqualTo(num(p.get("id")));
		assertThat(num(ms.get(2).get("pedido_id"))).isEqualTo(num(p.get("id")));
	}

	// port: test_spec41_servidor.py::test_ca41_10_mensagem_do_cliente_e_do_atendente_ficam_nulas, test_ca41_10_mensagem_antiga_sem_pedido_vem_nula
	@Test
	void ca12_30_mensagem_do_cliente_e_do_atendente_ficam_nulas() {
		saidaIa(Map.of());
		atendente("Aqui é o Zé, assumo.");
		assertThat(mensagensDaConversa().stream().filter(m -> !"assistant".equals(m.get("papel"))).allMatch(m -> m.get("pedido_id") == null)).isTrue();
	}

	// port: test_spec41_servidor.py::test_ca41_10_apagar_o_pedido_deixa_o_campo_nulo_e_mantem_a_mensagem, test_ca41_10_banco_consistente_depois_do_envio
	@Test
	void ca12_30_apagar_o_pedido_deixa_o_campo_nulo_e_o_banco_fica_consistente() {
		saidaIa(Map.of());
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
		int antes = mensagensDaConversa().size();
		jdbc.sql("DELETE FROM atendimento_pedido").update();
		var ms = mensagensDaConversa();
		assertThat(ms).hasSize(antes);
		assertThat(ms.stream().allMatch(m -> m.get("pedido_id") == null)).isTrue();
	}

	// port: test_spec41_servidor.py::test_ca41_10_transferencia_pela_empresa_com_mensagem_liga_ao_pedido
	@Test
	void ca12_31_a_mensagem_da_transferencia_pela_empresa_liga_ao_pedido() {
		empresa.responder("transferir", Map.of("mensagem_cliente", "Vou chamar um colega."));
		ligar("ia_primeiro");
		cicloCom("quero falar com humano");
		var p = pedidoUnico();
		var ia = mensagensDaConversa().stream().filter(m -> "assistant".equals(m.get("papel"))).toList();
		assertThat(ia).isNotEmpty();
		assertThat(ia.stream().allMatch(m -> num(m.get("pedido_id")) == num(p.get("id")))).isTrue();
	}

	// port: test_spec41_servidor.py::test_ca41_10_pedido_inexistente_viola_fk
	@Test
	void ca12_30_pedido_inexistente_viola_a_chave_estrangeira() {
		cliente("oi");
		long c = convA();
		assertThatThrownBy(
				() -> jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, pedido_id) VALUES (?, ?, 'assistant', 'oi', ?, 987654)")
						.params(c, CLI, agora()).update())
				.isInstanceOf(Exception.class);
	}

	// port: test_spec43_passagem.py::test_ca43_4_instrucao_do_nuvem_nao_pede_para_avisar_de_atendente, test_qa_spec43_ataques.py::test_ca43_4_instrucao_do_nuvem_so_cita_atendente_na_proibicao
	@Test
	void ca12_24_a_instrucao_do_nuvem_so_cita_atendente_na_proibicao() {
		String linha = IaNaNuvem.REGRAS.lines().filter(l -> l.startsWith("- transferir")).findFirst().orElseThrow();
		assertThat(linha).doesNotContain("avisando que um atendente")
				.contains("Nunca mencione atendente, transferência, outra pessoa nem IA");
		String semProibicao = linha.replace("Nunca mencione atendente, transferência, outra pessoa nem IA nessa frase.", "");
		String trecho = semProibicao.split("Em mensagem_cliente", 2)[1].toLowerCase();
		assertThat(trecho).doesNotContain("atendente").doesNotContain("avisando");
		var props = mapa(mapa(IaNaNuvem.FERRAMENTA.get("input_schema")).get("properties"));
		String desc = (String) mapa(props.get("mensagem_cliente")).get("description");
		assertThat(desc).contains("verificar e retornar").contains("Sem mencionar atendente, transferência, outra pessoa nem IA");
		assertThat(desc.replace("Sem mencionar atendente, transferência, outra pessoa nem IA", "").toLowerCase()).doesNotContain("atendente");
	}

	// port: test_spec43_passagem.py::test_ca43_3_numero_novo_nasce_com_o_texto_novo
	@Test
	void ca12_31_o_numero_novo_nasce_com_a_mensagem_de_transferencia_da_passagem() {
		assertThat(configs.config(numA).mensagemTransferencia()).isEqualTo("Vou verificar os detalhes com atenção e já te retorno.");
	}

	// port: test_nono_digito_empresa.py::test_nono_v1_cliente_e_atendente_normalizados_e_banco_intacto
	@Test
	void ca12_22_o_pedido_normaliza_o_nono_digito_do_cliente_e_do_atendente_e_o_banco_nao_muda() {
		jdbc.sql("UPDATE numero SET telefone = '554299990021' WHERE id = ?").param(numA).update();
		ligar("ia_primeiro");
		clienteEm("atend-a", numA, JID12, "Oi, quero ajuda");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);
		var corpo = empresa.pedidos().getFirst();
		assertThat(corpo.get("versao")).isEqualTo(1);
		assertThat(mapa(corpo.get("cliente")).get("telefone")).isEqualTo(CEL13);
		assertThat(mapa(corpo.get("atendente")).get("telefone")).isEqualTo("5542999990021");
		assertThat(conversaId(numA, JID12)).isNotNull();
		assertThat(jdbc.sql("SELECT telefone FROM numero WHERE id = ?").param(numA).query(String.class).single()).isEqualTo("554299990021");
		assertThat(conversaId(numA, CEL13 + SUFIXO)).isNull();
		assertThat(envios().stream().allMatch(e -> JID12.startsWith(e.number()))).isTrue();
	}

	// port: test_nono_digito_empresa.py::test_nono_v1_13_digitos_ficam_como_estao, test_nono_v1_numero_sem_telefone_nao_poe_campo_atendente_telefone
	@Test
	void ca12_22_treze_digitos_ficam_e_numero_sem_telefone_nao_poe_o_campo() {
		ligarSombra();
		cicloCom("Oi");
		var corpo = empresa.pedidos().getFirst();
		assertThat(mapa(corpo.get("cliente")).get("telefone")).isEqualTo(CLI_TEL);
		assertThat(mapa(corpo.get("atendente")).get("telefone")).isEqualTo(A_TEL);
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numA).update();
		evo.fetchVazio(true); // o canal real regravaria o telefone pelo ownerJid (canal.py:369); o fake do Python não
		clienteEm("atend-a", numA, JID12, "Oi");
		long c = conversaId(numA, JID12);
		long ultima = montagem.ultimaDoCliente(c);
		var v1 = montagem.montar(c, configs.config(numA), "id-x", "real", ultima);
		assertThat(mapa(v1.pedido().get("atendente")).containsKey("telefone")).isFalse();
		assertThat(mapa(v1.pedido().get("cliente")).get("telefone")).isEqualTo(CEL13);
	}

	// port: test_nono_digito_empresa.py::test_nono_v1_sombra_normaliza_e_nao_envia_ao_cliente
	@Test
	void ca12_22_o_sombra_normaliza_o_nono_e_nao_envia_ao_cliente() {
		ligarSombra();
		clienteEm("atend-a", numA, JID12, "Oi");
		vencer();
		rodarAgendador();
		var corpo = empresa.pedidos().getFirst();
		assertThat(corpo.get("modo")).isEqualTo("sombra");
		assertThat(mapa(corpo.get("cliente")).get("telefone")).isEqualTo(CEL13);
		assertThat(envios()).isEmpty();
	}
}
