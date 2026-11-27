package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAV.17 (o número do Início por cliente, RLS) e a retenção da D12.5: o expurgo diário apaga o resumo com o mesmo prazo das mensagens (e só ele), a
 * exclusão por titular leva o resumo junto com a conversa. (A rota {@code GET /api/cliente/inicio} é da fatia P, que não está neste repositório: aqui
 * fica o serviço que ela chama, {@link ProximosPassos#contar()}.)
 */
@Timeout(240)
class ProximosPassosDoClienteTest extends BaseDoAtendimento {

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 20, 4, 0, 0);
	private static final java.time.format.DateTimeFormatter F = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final long NUMERO_DE_B = 201;

	@Autowired
	ProximosPassos proximosPassos;

	private void linha(long conversa, String chave, String situacao, LocalDateTime criadoEm) {
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'Maria', 'limpeza de pele', 'terça', ?, ?, ?)")
				.params(conversa, numA, chave, situacao, F.format(criadoEm), F.format(criadoEm)).update();
	}

	private void semearB(int preAgendados) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, telefone, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', '5500000000031', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (201, " + NUMERO_DE_B
						+ ", '5542999990009@s.whatsapp.net', 'B', 'individual', 'MODULO', 'atendimento', true, now())");
		for (int i = 0; i < preAgendados; i++) {
			banco.semearComoDono(2,
					"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, "
							+ "atualizado_em) VALUES (201, " + NUMERO_DE_B + ", 'b-" + i + "', 'Ana', 'peeling', 'sábado', 'pre_agendado', now(), now())");
		}
	}

	private ProximosPassos.Contagem contagemDe(long cliente) {
		return ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(cliente), () -> proximosPassos.contar()));
	}

	@Test
	void cav17_1_o_inicio_de_b_mostra_so_os_pre_agendamentos_de_b() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		for (int i = 0; i < 5; i++) {
			linha(c, "a-" + i, "pre_agendado", AGORA.minusDays(1));
		}
		linha(c, "a-marcado", "marcado", AGORA.minusDays(1));
		linha(c, "a-cancelado", "cancelado", AGORA.minusDays(1));
		semearB(3);
		assertThat(contagemDe(2)).isEqualTo(new ProximosPassos.Contagem(3, 0));
		assertThat(contagemDe(1)).as("o de A não ganha os de B; marcado conta à parte e cancelado não conta").isEqualTo(new ProximosPassos.Contagem(5, 1));
	}

	@Test
	void cav17_2_cliente_sem_pre_agendamento_tem_zero() {
		assertThat(contagemDe(1)).isEqualTo(new ProximosPassos.Contagem(0, 0));
	}

	@Test
	void d12_5_o_expurgo_apaga_o_resumo_com_o_prazo_das_mensagens_e_o_mapa_de_contagens_nao_ganha_chave() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		linha(c, "velho", "pre_agendado", AGORA.minusDays(181));
		linha(c, "no_prazo", "marcado", AGORA.minusDays(180));
		linha(c, "novo", "pre_agendado", AGORA.minusDays(2));
		Map<String, Long> contagens = retencao.expurgar(AGORA);
		assertThat(jdbc.sql("SELECT wa_msg_id FROM proximo_passo ORDER BY wa_msg_id").query(String.class).list()).containsExactly("no_prazo", "novo");
		assertThat(contagens.keySet()).as("o conjunto de chaves é contrato do RetencaoTest").noneMatch(k -> k.contains("proximo"));
	}

	@Test
	void d12_5_a_exclusao_por_titular_leva_o_resumo_junto_com_a_conversa() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		long outra = semearConversa(numA, CLI2, "Ana", "ia");
		linha(c, "a", "pre_agendado", AGORA.minusDays(1));
		linha(outra, "b", "pre_agendado", AGORA.minusDays(1));
		retencao.apagarTitular(numA, CLI);
		assertThat(jdbc.sql("SELECT wa_msg_id FROM proximo_passo").query(String.class).list()).as("só o do outro contato fica").containsExactly("b");
	}

	@Test
	void a_chave_unica_e_por_conversa_e_wa_msg_id() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		long outra = semearConversa(numA, CLI2, "Ana", "ia");
		var resumo = new ProximoPasso("Maria", "limpeza de pele", "terça");
		assertThat(proximosPassos.gravar(c, numA, null, 7, resumo)).isTrue();
		assertThat(proximosPassos.gravar(c, numA, null, 7, resumo)).as("o mesmo pedido de novo: a mesma linha").isFalse();
		assertThat(proximosPassos.gravar(outra, numA, null, 7, resumo)).as("outra conversa, mesma chave").isTrue();
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).isEqualTo(2);
	}
}
