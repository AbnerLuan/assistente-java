package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Spec M com a chave {@code assistente.memoria-do-contato.ativo} desligada (o padrão): as rotas leem e apagam (apagar nunca é bloqueado, D6), mas escrever e ligar a opção do
 * número dão 404; desligar a opção vale.
 */
class MemoriaDoContatoChaveDesligadaRotasTest extends BaseDoPainelDoAtendimento {

	@Test
	void ler_e_apagar_valem_e_escrever_e_ligar_dao_404() {
		long conversa = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		String base = "/conversas/" + conversa + "/memoria";
		var ver = get(base);
		assertThat(ver.status()).isEqualTo(200);
		assertThat(ver.json().get("chave_ativa").asBoolean()).isFalse();
		assertThat(post(base + "/fatos", "{\"texto\":\"Prefere terça\"}").status()).isEqualTo(404);
		assertThat(put(base, "{\"sobre\":\"x\"}").status()).isEqualTo(404);
		assertThat(put("/numeros/" + numA + "/memoria", "{\"lembrar\":true}").status()).isEqualTo(404);
		assertThat(put("/numeros/" + numA + "/memoria", "{\"lembrar\":false}").status()).as("desligar vale sempre").isEqualTo(200);
		assertThat(delete(base).status()).isEqualTo(200);
		assertThat(contar("memoria_contato", "")).as("com a chave desligada nada é gravado: nem o marcador").isZero();
		assertThat(contar("memoria_numero", "")).isZero();
		// o que ficou de antes da chave desligar pode ser lido e apagado
		jdbc.sql("INSERT INTO memoria_fato (conversa_id, texto, origem, criado_em, atualizado_em) VALUES (?, 'Prefere terça', 'auto', now(), now())")
				.param(conversa).update();
		assertThat(get(base).json().get("fatos")).hasSize(1);
		assertThat(delete(base).status()).isEqualTo(200);
		assertThat(get(base).json().get("fatos")).isEmpty();
	}
}
