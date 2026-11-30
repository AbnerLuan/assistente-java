package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.memoria.ExtratorDaMemoria;
import br.com.confirmia.assistente.atendimento.memoria.MemoriaDoContato;
import br.com.confirmia.assistente.atendimento.memoria.NomeNoTexto;

/** Spec M: com o provedor empresa (sem a nuvem) a extração não chama a Anthropic; e, com a chave geral desligada, {@code {nome}} fica como foi escrito e nada novo é gravado. */
class MemoriaDoContatoSemNuvemTest extends BaseDoAgendador {

	@Autowired
	private MemoriaDoContato memoria;
	@Autowired
	private ExtratorDaMemoria extrator;
	@Autowired
	private NomeNoTexto nomes;

	@Test
	void com_o_provedor_empresa_a_extracao_nao_chama_a_nuvem() {
		assertThat(provedor.nuvemAtiva()).isFalse();
		long conversa = semearConversa(numA, CLI, "Ana", "ia");
		semearMensagem(conversa, "user", "Quero limpeza de pele", "2026-10-16T13:50:00");
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = '2026-10-16T14:00:00' WHERE id = ?").param(conversa).update();
		jdbc.sql("INSERT INTO memoria_numero (numero_id, lembrar, atualizado_em) VALUES (?, true, now())").param(numA).update();
		assertThat(extrator.voltarEmCadaCliente()).isZero();
	}

	@Test
	void com_a_chave_desligada_o_nome_fica_literal_e_ligar_e_recusado() {
		assertThat(memoria.chaveAtiva()).isFalse();
		long conversa = semearConversa(numA, CLI, "Ana", "ia");
		var c = new ConversaDoModulo(conversa, numA, CLI, "Ana", true, "MODULO", "atendimento");
		String texto = "Oi, {nome}! { Nome } {interesse}\n";
		assertThat(nomes.aplicar(texto, c)).isEqualTo(texto);
		assertThat(nomes.temOutraVariavelDeMemoria(texto)).isFalse();
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> memoria.definirLembrar(numA, true)).isInstanceOf(MemoriaDoContato.Desligada.class);
		memoria.definirLembrar(numA, false);
		assertThat(jdbc.sql("SELECT count(*) FROM memoria_numero").query(Long.class).single()).as("desligar sem nada ligado não cria linha").isZero();
	}
}
