package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.atendimento.indicadores.SemRespostaAgora;

/** Spec O, O3, item (d): o contato bloqueado (com o nono dígito) não é "cliente sem resposta" mesmo quando o jid da conversa vem sem o nono dígito. */
@Timeout(300)
class BloqueioNoSemRespostaTest extends BaseDosPortesFinais {

	private static final String CLI_SEM_NONO = "554299990001" + SUFIXO;

	@Autowired
	private SemRespostaAgora semResposta;

	@SuppressWarnings("unchecked")
	private List<Long> esperandoResposta() {
		return ((List<Map<String, Object>>) semResposta.listar(null, 50).get("conversas")).stream().map(c -> ((Number) c.get("conversa_id")).longValue())
				.toList();
	}

	@Test
	void cao3_bloqueio_com_o_nono_digito_tira_a_conversa_sem_o_nono_digito_dos_sem_resposta() {
		responderCom("A IA respondeu.");
		ligar("ia_primeiro");
		clienteEm("atend-a", numA, CLI_SEM_NONO, "oi, tudo bem?");
		long conversa = conversaId(numA, CLI_SEM_NONO);
		vencer(3600);
		assertThat(esperandoResposta()).as("controle: sem o bloqueio a conversa espera resposta").contains(conversa);

		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')").params(numA, CLI).update();
		assertThat(esperandoResposta()).as("com o bloqueio (outra forma do jid) não espera").doesNotContain(conversa);
	}
}
