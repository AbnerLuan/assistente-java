package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** Spec LD, LD5, D8 e P8, CALD.19: a limpeza diária apaga o lead com a última atualização há mais de 12 meses, em qualquer status, e mantém os mais novos (relógio injetado). */
class LimpezaDosLeadsTest extends BaseDosLeads {

	@Autowired
	private java.util.List<ParteDoExpurgo> partes;

	private java.util.Optional<String> limpar() {
		var parte = partes.stream().filter(p -> p.mensagemDeFalha().contains("leads")).findFirst().orElseThrow();
		assertThat(parte.daCamada()).as("roda sem cliente, na camada da equipe").isTrue();
		return ForaDoContexto.chamar(parte::expurgar);
	}

	private void lead(String numero, String status, String atualizadoEmComoDias) {
		String motivo = status.equals("perdido") ? "'preco'" : "NULL";
		semearComoDono(
				"INSERT INTO equipe.lead (nome, whatsapp, nicho, pagina, status, motivo_perda, politica_versao, criado_em, atualizado_em) VALUES ('Sintético', '"
						+ numero
						+ "', 'outro', '/', '" + status + "', " + motivo + ", '4', '" + relogio.instant() + "'::timestamptz - interval '" + atualizadoEmComoDias
						+ "', '"
						+ relogio.instant() + "'::timestamptz - interval '" + atualizadoEmComoDias + "')");
	}

	@Test
	void cald19_apaga_os_de_mais_de_12_meses_em_qualquer_status_e_mantem_os_mais_novos() {
		lead("5542900000001", "novo", "13 months");
		lead("5542900000002", "em_contato", "13 months");
		lead("5542900000003", "perdido", "366 days");
		lead("5542900000004", "virou_cliente", "13 months");
		lead("5542900000005", "novo", "11 months");
		lead("5542900000006", "perdido", "1 day");
		var mensagem = limpar();
		assertThat(mensagem).isPresent();
		assertThat(mensagem.get()).contains("4").doesNotContain("5542");
		assertThat(escalarNaCamada(String.class, "SELECT string_agg(whatsapp, ',' ORDER BY id) FROM equipe.lead")).isEqualTo("5542900000005,5542900000006");
		assertThat(limpar()).as("nada a apagar, nada a dizer").isEmpty();
	}

	@Test
	void cald19_o_relogio_injetado_decide_e_a_atualizacao_renova_o_prazo() {
		enviarLead(lead());
		relogio.avancar(Duration.ofDays(364));
		limpar();
		assertThat(totalDeLeads()).isEqualTo(1);
		// o mesmo número de novo renova o prazo (atualizado_em)
		enviarLead(lead());
		relogio.avancar(Duration.ofDays(200));
		limpar();
		assertThat(totalDeLeads()).isEqualTo(1);
		relogio.avancar(Duration.ofDays(170));
		limpar();
		assertThat(totalDeLeads()).isZero();
	}
}
