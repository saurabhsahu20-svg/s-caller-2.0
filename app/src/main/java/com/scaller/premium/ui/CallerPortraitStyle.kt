package com.scaller.premium.ui

import com.scaller.premium.telecom.CallInfo
import java.text.Normalizer
import java.util.Locale

internal enum class CallerPortraitStyle(val asset: String) {
    CLASSIC("caller_fallback_3d.webp"),
    LAVENDER("caller_lavender.webp"),
    BEANIE("caller_beanie.webp")
}

private val nameToken = Regex("[\\p{L}\\p{M}]+")
private val titles = setOf("mr", "mrs", "ms", "miss", "dr", "shri", "smt", "श्री", "श्रीमती", "डॉ", "कुमारी", "सुश्री")

private fun words(text: String) = text.trim().split(Regex("\\s+")).toSet()

private val lavenderNames = words("""
    ananya ananyaah aditi aakanksha akanksha aarti arti aastha astha aayushi ayushi aishwarya akshara akshita
    anjali ankita anushka anuradha anita aneeta aparna archana aradhya avantika avni avani bhoomi bhumi bhavna bhavana
    deepti dipti deepa deepika devika divya diksha disha durga ekta garima gauri gayatri geeta gita hema isha eesha ishita jaya jyoti
    kajal kalpana kamla kamala kanika karishma kavita kavitha khushi kiranmayi kirti kriti lakshmi laxmi lata lavanya
    madhuri mala mamta manisha maya meena meenakshi meera mira megha monika muskan naina nandini neelam neetu neha nidhi nikita
    pallavi parvati payal pooja puja prachi pragya pratibha priyanka priya preeti priti poonam radha radhika ragini
    rani rashmi reena rekha renuka riya rhea ritika ritu sakshi saloni sanjana sara sarah sarita savita seema seeta sita
    shalini shivani shraddha shreya shweta smita sneha sonali sonam sonia srishti sudha sunita sushma swati tanvi
    tanya trisha uma urvashi vaishali vandana varsha vasudha vidya yamini zoya mom mummy mamma mausi didi
    अनन्या अदिति आकांक्षा आरती आस्था आयुषी ऐश्वर्या अक्षरा अक्षिता अंजलि अंकिता अनुष्का अनुराधा अनीता अपर्णा अर्चना आराध्या अवनि भूमि भावना
    दीप्ति दीपा दीपिका देविका दिव्या दीक्षा दिशा दुर्गा एकता गरिमा गौरी गायत्री गीता हेमा ईशा इशिता जया ज्योति काजल कल्पना कमला कनिका करिश्मा कविता खुशी
    कीर्ति कृति लक्ष्मी लता लावण्या माधुरी माला ममता मनीषा माया मीना मीनाक्षी मीरा मेघा मोनिका मुस्कान नैना नंदिनी नीलम नीतू नेहा निधि निकिता
    पल्लवी पार्वती पायल पूजा प्राची प्रज्ञा प्रतिभा प्रियंका प्रिया प्रीति पूनम राधा राधिका रागिनी रानी रश्मि रीना रेखा रेणुका रिया ऋतिका ऋतु
    साक्षी सलोनी संजना सारा सरिता सविता सीमा सीता शालिनी शिवानी श्रद्धा श्रेया श्वेता स्मिता स्नेहा सोनाली सोनिया सृष्टि सुधा सुनीता सुषमा स्वाति
    तन्वी तान्या त्रिशा उमा उर्वशी वैशाली वंदना वर्षा वसुधा विद्या यामिनी जोया माँ मां मम्मी दीदी मौसी
""")

private val beanieNames = words("""
    kabir kabeer saurabh sourabh saurav aarav aakash akash aaditya aditya aaryan aryan abhay abhinav abhishek ajay akhil akshat akshay
    alok aman amar amit anand anil aniket anish ankur ankush anshul arjun arvind ashish ashok atharv atul ayush bharat bhavesh
    chirag deepak devendra dhruv dilip dinesh ganesh gaurav girish gopal govind harsh hemant hitesh ishaan ishan jagdish jai jay jatin
    kailash kamal kapil karan kartik kaushal keshav kumar kunal lalit mahesh manav manish manoj mayank mohan mohit mukesh
    naveen navin neeraj nikhil nilesh nishant nitin pankaj naman pradeep pradip pramod pranav prashant pratik prem rahul raj rajan
    rajat rajeev rajiv rajesh rakesh ramesh ranjan ravi ravindra ritesh rohan rohit sachin sagar sahil sameer samir sandeep sanjay
    sanjeev satish saurabh shailesh shashank shivam shubham siddharth soham sumit suresh tarun tushar uday umesh varun vedant vikas
    vikram vinay vinod vipin virat vivek yash yusuf dad papa daddy bhai bhaiya chacha mama
    कबीर सौरभ सौरव आरव आकाश आदित्य आर्यन अभय अभिनव अभिषेक अजय अखिल अक्षत अक्षय आलोक अमन अमर अमित आनंद अनिल अनिकेत अनीश अंकुर अंकुश अंशुल
    अर्जुन अरविंद आशीष अशोक अथर्व अतुल आयुष भरत भावेश चिराग दीपक देवेंद्र ध्रुव दिलीप दिनेश गणेश गौरव गिरीश गोपाल गोविंद हर्ष हेमंत हितेश ईशान जगदीश जय जतिन
    कैलाश कमल कपिल करण कार्तिक कौशल केशव कुमार कुणाल ललित महेश मानव मनीष मनोज मयंक मोहन मोहित मुकेश नवीन नीरज निखिल नीलेश निशांत नितिन
    पंकज नमन प्रदीप प्रमोद प्रणव प्रशांत प्रतीक प्रेम राहुल राज राजन रजत राजीव राजेश राकेश रमेश रंजन रवि रवींद्र रितेश रोहन रोहित सचिन सागर साहिल समीर
    संदीप संजय संजीव सतीश शैलेश शशांक शिवम शुभम सिद्धार्थ सोहम सुमित सुरेश तरुण तुषार उदय उमेश वरुण वेदांत विकास विक्रम विनय विनोद विपिन विराट विवेक
    यश यूसुफ पापा भाई भैया चाचा मामा
""")

internal fun callerGivenName(call: CallInfo): String? {
    val name = call.savedContactName?.takeIf { it.isNotBlank() }
        ?: call.displayName.takeIf { call.networkCallerName } ?: return null
    return nameToken.findAll(Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.ROOT))
        .map { it.value }.firstOrNull { it !in titles }
}

internal fun callerPortraitStyle(givenName: String?): CallerPortraitStyle = when (givenName) {
    null -> CallerPortraitStyle.CLASSIC
    in lavenderNames -> CallerPortraitStyle.LAVENDER
    in beanieNames -> CallerPortraitStyle.BEANIE
    else -> CallerPortraitStyle.CLASSIC
}
