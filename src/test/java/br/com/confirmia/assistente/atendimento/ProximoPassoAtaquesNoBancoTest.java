package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da fatia VP no banco: isolamento A/B (RLS) em leitura e escrita, o expurgo diário percorrendo os clientes (D12.5), e o resumo de B que nunca chega
 * ao aviso de A.
 */
@Timeout(300)
class ProximoPassoAtaquesNoBancoTest extends BaseDoAtendimento {

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 20, 4, 0, 0);
	private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final long NUMERO_DE_B = 201;
	private static final long CONVERSA_DE_B = 201;

	@Autowired
	ProximosPassos proximosPassos;
	@Autowired
	TarefasDoAtendimento tarefas;

	private void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, telefone, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', '5500000000031', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_B
						+ ", " + NUMERO_DE_B + ", '5542999990009@s.whatsapp.net', 'B', 'individual', 'MODULO', 'atendimento', true, now())");
	}

	private void linhaDeB(String chave, String criadoEm) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
						+ "VALUES (" + CONVERSA_DE_B + ", " + NUMERO_DE_B + ", '" + chave + "', 'SEGREDO-DE-B', 'botox-de-b', 'dia-de-b', 'pre_agendado', '"
						+ criadoEm + "', '" + criadoEm + "')");
	}

	private void linhaDeA(long conversa, String chave, LocalDateTime criadoEm) {
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'Maria', 'limpeza de pele', 'terça', 'pre_agendado', ?, ?)")
				.params(conversa, numA, chave, F.format(criadoEm), F.format(criadoEm)).update();
	}

	private <T> T como(long cliente, java.util.concurrent.Callable<T> corpo) {
		return ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(cliente), () -> {
			try {
				return corpo.call();
			}
			catch (RuntimeException erro) {
				throw erro;
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}));
	}

	private long contarComo(long cliente) {
		return como(cliente, () -> jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single());
	}

	@Test
	void cav17_c1_a_nao_le_as_linhas_de_b_e_b_nao_le_as_de_a() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		linhaDeA(c, "a1", AGORA);
		semearB();
		linhaDeB("b1", "2026-11-20T04:00:00");
		assertThat(contarComo(1)).isEqualTo(1);
		assertThat(contarComo(2)).isEqualTo(1);
		assertThat(como(1, () -> jdbc.sql("SELECT count(*) FROM proximo_passo WHERE nome = 'SEGREDO-DE-B'").query(Long.class).single())).isZero();
		assertThat(como(1, () -> proximosPassos.preAgendadoDaConversa(CONVERSA_DE_B))).as("o resumo de B por id de conversa, de dentro de A").isNull();
		assertThat(como(2, () -> proximosPassos.contar())).isEqualTo(new ProximosPassos.Contagem(1, 0));
	}

	@Test
	void cav17_c2_a_nao_grava_resumo_em_conversa_de_b_nem_com_tenant_id_de_b() {
		semearB();
		assertThatThrownBy(() -> como(1, () -> proximosPassos.gravar(CONVERSA_DE_B, NUMERO_DE_B, null, 1, new ProximoPasso("Maria", "x", "y"))))
				.as("FK composta (tenant_id, conversa_id): a conversa 201 não é de A").isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> como(1, () -> jdbc.sql("INSERT INTO proximo_passo (tenant_id, conversa_id, numero_id, wa_msg_id, nome, procedimento, "
				+ "preferencia_horario, situacao, criado_em, atualizado_em) VALUES (2, 201, 201, 'x', 'n', 'p', 'h', 'pre_agendado', now(), now())").update()))
				.as("WITH CHECK da política: tenant_id de outro cliente").isInstanceOf(RuntimeException.class);
		assertThat(contarComo(2)).isZero();
	}

	@Test
	void cav17_c3_a_nao_altera_nem_apaga_linha_de_b() {
		semearB();
		linhaDeB("b1", "2026-11-20T04:00:00");
		assertThat(como(1, () -> jdbc.sql("UPDATE proximo_passo SET situacao = 'cancelado'").update())).isZero();
		assertThat(como(1, () -> jdbc.sql("DELETE FROM proximo_passo").update())).isZero();
		assertThat(como(2, () -> jdbc.sql("SELECT situacao FROM proximo_passo").query(String.class).single())).isEqualTo("pre_agendado");
	}

	@Test
	void cav17_c4_a_chave_unica_e_por_cliente_o_mesmo_wa_msg_id_e_conversa_em_clientes_diferentes_nao_colide() {
		semearB();
		long c = semearConversa(numA, CLI, "Maria", "ia");
		linhaDeA(c, "igual", AGORA);
		linhaDeB("igual", "2026-11-20T04:00:00");
		assertThat(contarComo(1)).isEqualTo(1);
		assertThat(contarComo(2)).isEqualTo(1);
	}

	@Test
	void cav17_c5_o_situacao_fora_da_lista_e_recusada_pelo_banco() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, "
				+ "criado_em, atualizado_em) VALUES (?, ?, 'x', 'n', 'p', 'h', 'confirmado', now(), now())").params(c, numA).update())
				.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, "
				+ "criado_em, atualizado_em) VALUES (?, ?, 'x', NULL, 'p', 'h', 'pre_agendado', now(), now())").params(c, numA).update())
				.isInstanceOf(RuntimeException.class);
	}

	@Test
	void d12_5_c6_o_expurgo_do_atendimento_percorre_os_clientes_e_cada_um_perde_so_o_que_passou_do_prazo() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearB();
		linhaDeA(c, "a-velho", AGORA.minusDays(400));
		linhaDeA(c, "a-novo", AGORA.minusDays(3));
		linhaDeB("b-velho", F.format(AGORA.minusDays(400)));
		linhaDeB("b-novo", F.format(AGORA.minusDays(3)));
		ForaDoContexto.executar(() -> tarefas.expurgarEmCadaCliente(AGORA));
		assertThat(jdbc.sql("SELECT wa_msg_id FROM proximo_passo").query(String.class).list()).containsExactly("a-novo");
		assertThat(como(2, () -> jdbc.sql("SELECT wa_msg_id FROM proximo_passo").query(String.class).list())).containsExactly("b-novo");
	}

	@Test
	void d12_5_c7_o_expurgo_de_a_sozinho_nao_toca_a_linha_velha_de_b() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearB();
		linhaDeA(c, "a-velho", AGORA.minusDays(400));
		linhaDeB("b-velho", F.format(AGORA.minusDays(400)));
		retencao.expurgar(AGORA);
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).isZero();
		assertThat(contarComo(2)).as("a retenção rodou no contexto de A").isEqualTo(1);
	}

	@Test
	void d12_5_c8_o_expurgo_apaga_por_criado_em_e_nao_por_atualizado_em_ou_situacao() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		linhaDeA(c, "marcado-velho", AGORA.minusDays(181));
		jdbc.sql("UPDATE proximo_passo SET situacao = 'marcado', atualizado_em = ?").param(F.format(AGORA)).update();
		retencao.expurgar(AGORA);
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).as("o prazo é o das mensagens, contado da criação").isZero();
	}
}
