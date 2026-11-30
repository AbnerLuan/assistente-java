package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;

/**
 * Spec O, O3: as duas listas de "a IA não responde" ficam, cada uma com o efeito que tem. {@code contato_ignorado} é "Não é cliente" (a IA não responde, a conversa fica livre) e
 * {@code bloqueio_contato} é "Pediu para não ser atendido" (silencia a conversa e é a lista de supressão). Aqui: (a) a exclusão por titular apaga a linha de "Não é cliente" e mantém o bloqueio;
 * (d) o bloqueio casa com ou sem o nono dígito (a chave de {@code ContatosIgnorados.chaveSql}) nas consultas.
 */
class BloqueioEListaDaIaTest extends BaseDoPainelDoAtendimento {

	/** O contato como o Evolution costuma mandar: sem o nono dígito. */
	private static final String CLI_SEM_NONO = "554299990001@s.whatsapp.net";

	@Autowired
	private ContatosIgnorados ignorados;

	private long quantosBloqueios(String jid) {
		return contar("bloqueio_contato", "numero_id = ? AND jid = ?", numA, jid);
	}

	// item (a)
	@Test
	void cao3_a_exclusao_por_titular_apaga_a_linha_de_nao_e_cliente_com_ou_sem_o_nono_digito_e_mantem_o_bloqueio() {
		long c = conversaDoAtendimento(numA, CLI_SEM_NONO, "ia", "Colega");
		ignorados.incluir(numA, CLI_TEL, "Colega", "teste");
		bloquearNoBanco(numA, CLI_SEM_NONO);
		long outra = conversaDoAtendimento(numA, CLI2, "ia", "Outro");
		ignorados.incluir(numA, "5542999990002", "", "teste");

		var contagem = delete("/contatos/" + numA + "/" + CLI_SEM_NONO);
		assertThat(contagem.status()).as(contagem.corpo()).isEqualTo(200);

		assertThat(contar("conversa", "id = ?", c)).as("a conversa foi apagada").isZero();
		assertThat(contar("contato_ignorado", "numero_id = ?", numA)).as("só o contato apagado sai da lista").isEqualTo(1);
		assertThat(contar("contato_ignorado", "numero_id = ? AND contato = ?", numA, "5542999990002")).isEqualTo(1);
		assertThat(contar("conversa", "id = ?", outra)).isEqualTo(1);
		assertThat(quantosBloqueios(CLI_SEM_NONO)).as("o bloqueio fica: é a lista de supressão").isEqualTo(1);
	}

	@Test
	void cao3_a_exclusao_por_titular_sem_conversa_tambem_tira_o_contato_da_lista() {
		ignorados.incluir(numA, CLI_TEL, "", "teste");
		var r = delete("/contatos/" + numA + "/" + CLI);
		assertThat(r.status()).isEqualTo(200);
		assertThat(contar("contato_ignorado", "numero_id = ?", numA)).isZero();
	}

	// item (d)
	@Test
	void cao3_bloqueio_casa_com_e_sem_o_nono_digito_nas_consultas() {
		long c = conversaDoAtendimento(numA, CLI_SEM_NONO, "ia", "Colega");
		bloquearNoBanco(numA, CLI);

		assertThat(bloqueios.bloqueado(numA, CLI_SEM_NONO)).as("o jid sem o 9 casa com o bloqueio com o 9").isTrue();
		assertThat(bloqueios.bloqueado(numA, CLI)).isTrue();
		assertThat(bloqueios.bloqueado(numB, CLI_SEM_NONO)).as("é por número").isFalse();
		assertThat(get("/conversas/" + c).json().get("bloqueado").asBoolean()).as("a ficha da conversa mostra o bloqueio").isTrue();
		assertThat(get("/conversas?numero_id=" + numA).json().get(0).get("bloqueado").asBoolean()).isTrue();
		assertThat(get("/numeros/" + numA + "/bloqueios").json()).hasSize(1);
	}

	@Test
	void cao3_desbloquear_pela_outra_forma_do_jid_tira_o_bloqueio_e_a_conversa_vai_para_humano() {
		long c = conversaDoAtendimento(numA, CLI_SEM_NONO, "ia", "Colega");
		var r = post("/numeros/" + numA + "/bloqueios", "{\"jid\":\"" + CLI + "\"}");
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		assertThat(estadoDe(numA, CLI_SEM_NONO)).as("a conversa (sem o 9) foi silenciada pelo bloqueio (com o 9)").isEqualTo("silenciada");
		var outra = post("/numeros/" + numA + "/bloqueios", "{\"jid\":\"" + CLI_SEM_NONO + "\",\"motivo\":\"novo motivo\"}");
		assertThat(outra.status()).as("a outra forma atualiza, não duplica").isEqualTo(201);
		assertThat(outra.json().get("jid").asString()).as("devolve a linha que já existia").isEqualTo(CLI);
		assertThat(outra.json().get("motivo").asString()).isEqualTo("novo motivo");
		assertThat(contar("bloqueio_contato", "numero_id = ?", numA)).isEqualTo(1);

		assertThat(delete("/numeros/" + numA + "/bloqueios/" + CLI_SEM_NONO).status()).isEqualTo(200);
		assertThat(contar("bloqueio_contato", "numero_id = ?", numA)).isZero();
		assertThat(estadoDe(numA, CLI_SEM_NONO)).isEqualTo("humano");
		assertThat(c).isPositive();
	}
}
