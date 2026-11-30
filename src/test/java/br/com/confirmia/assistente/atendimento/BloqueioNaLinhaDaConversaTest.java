package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Spec O, O3, item (d): a linha de estado de uma conversa nova nasce silenciada quando o contato está bloqueado, com ou sem o nono dígito no jid. */
class BloqueioNaLinhaDaConversaTest extends BaseDoAtendimento {

	private static final String CLI_SEM_NONO = "554299990001" + SUFIXO;

	@Test
	void cao3_conversa_de_jid_sem_o_nono_digito_nasce_silenciada_se_o_bloqueio_e_com_o_nono() {
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')").params(numA, CLI).update();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'Colega', 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI_SEM_NONO).update();
		estado.garantirLinha(estado.conversaPorJid(numA, CLI_SEM_NONO));
		assertThat(estadoDe(numA, CLI_SEM_NONO)).isEqualTo("silenciada");
		assertThat(estado.bloqueado(numA, CLI_SEM_NONO)).isTrue();
	}

	@Test
	void controle_sem_bloqueio_a_conversa_nasce_na_ia() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'Colega', 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI_SEM_NONO).update();
		estado.garantirLinha(estado.conversaPorJid(numA, CLI_SEM_NONO));
		assertThat(estadoDe(numA, CLI_SEM_NONO)).isEqualTo("ia");
	}
}
