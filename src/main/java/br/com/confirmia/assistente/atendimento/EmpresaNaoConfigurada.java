package br.com.confirmia.assistente.atendimento;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/** O padrão da D4: sem endpoint nem gateway configurados, como o Python sem ATENDIMENTO_LLM_URL. */
@Component
@NoPerfilAtendimento
public class EmpresaNaoConfigurada implements EmpresaDoAtendimento {
}
