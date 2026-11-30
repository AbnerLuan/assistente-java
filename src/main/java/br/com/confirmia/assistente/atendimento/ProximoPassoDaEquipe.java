package br.com.confirmia.assistente.atendimento;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.nicho.ModelosPublicados;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao.Cadastro;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao.ConfigDoNumero;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * O "próximo passo da equipe" da ficha do cliente (spec K1, G4; refeito na spec U5, lote 4, U13). Uma regra só, para a ficha do cliente e a ficha do cadastro.
 *
 * <p>
 * <b>Definição:</b> o cartão só existe para o cliente aprovado e ativo cujas instruções e base, em todos os números, estão vazias ou iguais ao modelo do segmento (nada foi escrito
 * por quem conhece o negócio). Nesse caso o passo é {@link Aprovacao#PASSO_APLICAR_MODELO} enquanto nenhum número recebeu o modelo (ou o cliente ainda não tem número) e
 * {@link Aprovacao#PASSO_PREENCHER_SERVICOS} quando o modelo já foi aplicado e falta a seção "Serviços e preços" ({@link SecoesDaBase#temServicos}). Se alguma instrução ou base
 * difere do modelo, quem a escreveu já cuidou do assunto e o cartão não aparece, mesmo que ainda falte um serviço (isso é da tela "Configurar a IA" e do estado "a IA responde?").
 */
@Component
@NoPerfilAtendimento
public class ProximoPassoDaEquipe {

	private final Aprovacao aprovacao;
	private final ModelosPublicados modelos;

	ProximoPassoDaEquipe(Aprovacao aprovacao, ModelosPublicados modelos) {
		this.aprovacao = aprovacao;
		this.modelos = modelos;
	}

	/** O código do passo ({@code aplicar_modelo} ou {@code preencher_servicos}), ou {@code null} quando não há passo. Lê de dentro do cliente, como o resto da ficha. */
	public @Nullable String de(Cadastro cadastro) {
		if (cadastro.aprovadoEm() == null || !"ativo".equals(cadastro.situacao())) {
			return null;
		}
		List<ConfigDoNumero> numeros = aprovacao.configsParaOProximoPasso(cadastro);
		return passo(numeros, cadastro.nicho());
	}

	private @Nullable String passo(List<ConfigDoNumero> numeros, String nichoDoCadastro) {
		if (numeros.isEmpty()) {
			return Aprovacao.PASSO_APLICAR_MODELO;
		}
		boolean aplicado = false;
		boolean temServicos = false;
		for (ConfigDoNumero n : numeros) {
			String segmento = n.nicho() == null || n.nicho().isBlank() ? nichoDoCadastro : n.nicho();
			// O modelo que foi aplicado (a versão gravada no número); só sem versão vale o publicado hoje, para a publicação de uma versão nova não reabrir o cartão
			var modelo = n.nichoVersao() != null ? modelos.daVersao(segmento, n.nichoVersao()).or(() -> modelos.publicado(segmento))
					: modelos.publicado(segmento);
			String instrucoesDoModelo = modelo.map(m -> m.instrucoes()).orElse("");
			String baseDoModelo = modelo.map(m -> m.base()).orElse("");
			if (!vazioOuIgual(n.instrucoes(), instrucoesDoModelo) || !vazioOuIgual(n.base(), baseDoModelo)) {
				return null;
			}
			aplicado |= n.modeloAplicado();
			temServicos |= SecoesDaBase.temServicos(n.base());
		}
		if (!aplicado) {
			return Aprovacao.PASSO_APLICAR_MODELO;
		}
		return temServicos ? null : Aprovacao.PASSO_PREENCHER_SERVICOS;
	}

	private static boolean vazioOuIgual(@Nullable String texto, String modelo) {
		String atual = normalizado(texto);
		return atual.isEmpty() || atual.equals(normalizado(modelo));
	}

	private static String normalizado(@Nullable String texto) {
		return texto == null ? "" : texto.replace("\r\n", "\n").strip();
	}
}
